package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.CuisineRepository
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ShareInbox
import app.ajimi.data.geo.AddressResult
import app.ajimi.data.geo.AddressSearch
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.places.GoogleInfo
import app.ajimi.data.places.GooglePlaceLoader
import app.ajimi.data.toCandidate
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.cuisine.Cuisines
import app.ajimi.domain.geo.Nominatim
import app.ajimi.domain.geo.NumberProposal
import app.ajimi.domain.geo.Place
import app.ajimi.domain.geo.StreetNumber
import app.ajimi.domain.restaurant.DuplicateCandidate
import app.ajimi.domain.restaurant.DuplicateReason
import app.ajimi.domain.restaurant.Duplicates
import app.ajimi.domain.restaurant.PlaceEntry
import app.ajimi.domain.restaurant.RestaurantDraft
import app.ajimi.domain.restaurant.RestaurantError
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.RestaurantInput
import app.ajimi.domain.restaurant.SharedPlace
import app.ajimi.domain.restaurant.Tags
import app.ajimi.ui.components.FormDraft
import app.ajimi.ui.components.SaveFailure
import app.ajimi.ui.components.launchSave
import app.ajimi.ui.navigation.RestaurantEditRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val DUPLICATE_WAIT_MILLIS = 300L
private const val MAX_REQUESTS = 3

/** La recherche d'adresse en cours (Nominatim). */
data class AddressSearchState(
    val query: String = "",
    val busy: Boolean = false,
    val results: List<Place>? = null,
    /** Ce qui a été cherché, dans l'ordre : plus d'un texte quand le premier n'a rien donné. */
    val searched: List<String> = emptyList(),
    val failed: Boolean = false,
    /** « Depuis Google Maps » : un lien ou un identifiant sont aussi compris (AJI-171). */
    val fromGoogle: Boolean = false,
    /** Un identifiant ne dit rien sans clé Google. */
    val needsKey: Boolean = false,
)

/** Un resto du carnet qui ressemble à celui que l'on ajoute. [sure] : le même lien ou le même identifiant Google. */
data class AlreadyThere(val id: String, val name: String, val sure: Boolean)

enum class LocationState { IDLE, LOCATING, FOUND, UNAVAILABLE }

data class RestaurantEditState(
    val loaded: Boolean = false,
    val draft: RestaurantDraft = RestaurantDraft(),
    val errors: Set<RestaurantError> = emptySet(),
    /** Les champs à corriger, de haut en bas. */
    val invalid: List<RestaurantInput> = emptyList(),
    val busy: Boolean = false,
    /** Le dernier enregistrement a échoué : la saisie est gardée. */
    val failed: SaveFailure? = null,
    /** Non nul quand la fenêtre de recherche d'adresse est ouverte. */
    val search: AddressSearchState? = null,
    val location: LocationState = LocationState.IDLE,
    /** Un numéro de rue à accepter ou non : jamais ajouté d'office. */
    val number: NumberProposal? = null,
    /** Ce que Google dit du lieu donné, le temps de recopier son nom : jamais enregistré. */
    val google: GoogleInfo = GoogleInfo.Hidden,
)

internal fun RestaurantEntity.toDraft() = RestaurantDraft(
    name = name,
    address = address,
    district = district,
    cuisine = cuisine,
    priceLevel = priceLevel,
    tags = Tags.format(tags),
    recommendedBy = recommendedBy,
    note = note,
    sourceUrl = sourceUrl,
    latitude = latitude,
    longitude = longitude,
    openingHours = openingHours,
    status = status,
    phone = phone,
    bookingUrl = bookingUrl,
    closures = closures,
    diets = diets,
)

internal fun SharedPlace.toDraft() =
    RestaurantDraft(name = name, address = address, sourceUrl = url, latitude = latitude, longitude = longitude)

@HiltViewModel
class RestaurantEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: RestaurantRepository,
    private val cuisineRepository: CuisineRepository,
    shareInbox: ShareInbox,
    private val addressSearch: AddressSearch,
    private val currentLocation: CurrentLocation,
    private val google: GooglePlaceLoader,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<RestaurantEditRoute>()
    private val id = route.id
    val isNew = id == null

    private val mutable = MutableStateFlow(RestaurantEditState())
    val state: StateFlow<RestaurantEditState> = mutable.asStateFlow()

    private val form = FormDraft(savedStateHandle, RestaurantDraft.serializer()) { mutable.value.takeIf { it.loaded }?.draft }

    /** Il y a une saisie à perdre. */
    val changed: Boolean get() = form.changed

    /** Les types de cuisine à proposer. */
    val cuisines: StateFlow<List<Cuisine>> = cuisineRepository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Prévient d'un doublon avant de l'enregistrer. */
    @OptIn(FlowPreview::class)
    val alreadyThere: StateFlow<AlreadyThere?> = if (!isNew) {
        MutableStateFlow(null)
    } else {
        combine(
            repository.observeLists().map { lists -> (lists.toTry + lists.tried).map { it.restaurant.toCandidate() } },
            mutable.map { with(it.draft) { DuplicateCandidate("", name, sourceUrl, placeId, latitude, longitude) } }
                .distinctUntilChanged()
                .debounce(DUPLICATE_WAIT_MILLIS),
        ) { others, new ->
            Duplicates.like(new, others)?.let { (other, why) -> AlreadyThere(other.id, other.name, why == DuplicateReason.SAME_PLACE) }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    init {
        // Un lien partagé depuis une autre appli préremplit la fiche, à valider avant enregistrement. Il n'est là qu'une fois :
        // si Android a fermé l'app entre-temps, c'est la saisie gardée qui le rend.
        val shared = if (route.fromShare) shareInbox.consume() else null
        val restored = form.restored
        when {
            restored != null -> mutable.value = RestaurantEditState(loaded = true, draft = restored)
            id == null -> {
                open(shared?.toDraft() ?: RestaurantDraft())
                shared?.let { findPlace(it.url) }
            }
            else -> viewModelScope.launch { open(repository.get(id)?.toDraft() ?: RestaurantDraft()) }
        }
    }

    private fun open(draft: RestaurantDraft) {
        form.initial = draft
        mutable.update { it.copy(loaded = true, draft = draft) }
    }

    fun edit(change: (RestaurantDraft) -> RestaurantDraft) = mutable.update {
        val after = change(it.draft)
        // L'identifiant est celui du lien : un autre lien, un autre lieu.
        val sameLink = it.draft.sourceUrl.isEmpty() || after.sourceUrl == it.draft.sourceUrl
        it.copy(
            draft = if (sameLink) after else after.copy(placeId = ""),
            errors = emptySet(),
            invalid = emptyList(),
            // L'adresse a été reprise à la main : le numéro n'est plus pour elle.
            number = it.number.takeIf { _ -> after.address == it.draft.address },
        )
    }

    fun openSearch() = mutable.update { state ->
        val draft = state.draft
        // On part du nom et de l'adresse déjà saisis : souvent assez pour trouver le resto.
        val query = listOf(draft.name, draft.address).filter { it.isNotBlank() }.joinToString(" ").take(Nominatim.QUERY_MAX)
        state.copy(search = AddressSearchState(query = query))
    }

    /** « Depuis Google Maps » : un seul champ, pour un lien, un identifiant ou un nom. */
    fun openGoogle() = mutable.update { it.copy(search = AddressSearchState(fromGoogle = true)) }

    fun closeSearch() = mutable.update { it.copy(search = null) }

    fun searchQuery(query: String) = mutable.update { state ->
        val search = state.search ?: return@update state
        val max = if (search.fromGoogle) PlaceEntry.MAX else Nominatim.QUERY_MAX
        state.copy(search = search.copy(query = query.take(max), needsKey = false))
    }

    /** Lance la recherche : seulement sur action de l'utilisateur, jamais à chaque lettre. */
    fun search() {
        val search = mutable.value.search ?: return
        if (search.busy) return
        if (!search.fromGoogle) return search(search, search.query)
        when (val entry = PlaceEntry.read(search.query)) {
            PlaceEntry.Empty -> Unit
            is PlaceEntry.Link -> import(entry.place)
            is PlaceEntry.Id -> import(search, entry.placeId)
            is PlaceEntry.Search -> search(search, entry.query.take(Nominatim.QUERY_MAX))
        }
    }

    /** Comme un partage reçu de Google Maps, sans effacer ce qui est déjà saisi. */
    private fun import(place: SharedPlace) {
        mutable.update { state ->
            val d = state.draft
            state.copy(
                draft = d.copy(
                    name = d.name.ifBlank { place.name },
                    address = d.address.ifBlank { place.address },
                    sourceUrl = place.url,
                    latitude = place.latitude ?: d.latitude,
                    longitude = place.longitude ?: d.longitude,
                    placeId = "",
                ),
                search = null,
                errors = emptySet(),
                invalid = emptyList(),
                google = GoogleInfo.Hidden,
                number = null,
            )
        }
        findPlace(place.url)
    }

    private fun import(search: AddressSearchState, placeId: String) {
        mutable.update { it.copy(search = search.copy(busy = true, needsKey = false)) }
        viewModelScope.launch {
            val hasKey = google.hasKey()
            mutable.update { state ->
                val current = state.search ?: return@update state
                if (hasKey) {
                    state.copy(draft = state.draft.copy(placeId = placeId), search = null)
                } else {
                    state.copy(search = current.copy(busy = false, needsKey = true))
                }
            }
            if (mutable.value.draft.placeId == placeId) showGoogle(placeId)
        }
    }

    /** Avec une clé, l'identifiant Google du lien, et ce que Google dit du lieu si le lien n'en donnait pas le nom. */
    private fun findPlace(url: String) {
        viewModelScope.launch {
            val placeId = google.idOf(url)
            if (placeId.isEmpty()) return@launch
            val untouched = !form.changed
            mutable.update { if (it.draft.sourceUrl == url) it.copy(draft = it.draft.copy(placeId = placeId)) else it }
            if (untouched) form.initial = mutable.value.draft
            if (mutable.value.draft.placeId == placeId) showGoogle(placeId)
        }
    }

    /** Un appel compté par Google : seulement quand il faut son nom pour remplir la fiche. */
    private suspend fun showGoogle(placeId: String) {
        if (mutable.value.draft.name.isNotBlank()) return
        mutable.update { it.copy(google = GoogleInfo.Loading) }
        val info = google.load(placeId)
        mutable.update { it.copy(google = if (it.draft.placeId == placeId) info else GoogleInfo.Hidden) }
    }

    private fun search(search: AddressSearchState, query: String) {
        mutable.update { it.copy(search = search.copy(busy = true, failed = false, needsKey = false)) }
        viewModelScope.launch {
            val result = addressSearch.search(query)
            mutable.update { state ->
                val current = state.search ?: return@update state
                state.copy(
                    search = when (result) {
                        is AddressResult.Found -> current.copy(busy = false, results = result.places, searched = result.searched)
                        AddressResult.InvalidQuery -> current.copy(busy = false, results = emptyList(), searched = emptyList())
                        AddressResult.Unavailable -> current.copy(busy = false, failed = true)
                    },
                )
            }
        }
    }

    /** Reprend l'adresse, le quartier et la position du résultat choisi (et le nom s'il est vide). */
    fun choose(place: Place) {
        val searched = mutable.value.search?.searched.orEmpty()
        val typed = StreetNumber.typed(searched.firstOrNull().orEmpty(), place)
        mutable.update { fill(it, place).copy(number = typed) }
        // Trois demandes au plus par recherche, celle-ci comprise.
        if (typed != null || !StreetNumber.isWorthAsking(place) || searched.size >= MAX_REQUESTS) return
        viewModelScope.launch {
            val proposal = addressSearch.nearest(place)?.let { StreetNumber.nearby(place, it) } ?: return@launch
            // Entre-temps, l'adresse a pu être corrigée à la main.
            mutable.update { if (it.draft.address == place.address) it.copy(number = proposal) else it }
        }
    }

    fun acceptNumber() = mutable.update { state ->
        val number = state.number ?: return@update state
        state.copy(draft = state.draft.copy(address = StreetNumber.add(number.number, state.draft.address)), number = null)
    }

    fun refuseNumber() = mutable.update { it.copy(number = null) }

    private fun fill(state: RestaurantEditState, place: Place): RestaurantEditState {
        val d = state.draft
        return state.copy(
            draft = d.copy(
                name = d.name.ifBlank { place.name },
                address = place.address,
                district = place.district.ifBlank { d.district },
                latitude = place.latitude,
                longitude = place.longitude,
                openingHours = d.openingHours.ifBlank { place.openingHours },
                phone = d.phone.ifBlank { place.phone },
            ),
            search = null,
            errors = emptySet(),
            invalid = emptyList(),
        )
    }

    /** « Je suis ici » : à appeler une fois la permission de localisation approximative accordée. */
    fun locate() {
        if (mutable.value.location == LocationState.LOCATING) return
        mutable.update { it.copy(location = LocationState.LOCATING) }
        viewModelScope.launch {
            val position = currentLocation.get()
            mutable.update { state ->
                if (position == null) {
                    state.copy(location = LocationState.UNAVAILABLE)
                } else {
                    state.copy(
                        location = LocationState.FOUND,
                        draft = state.draft.copy(latitude = position.first, longitude = position.second),
                    )
                }
            }
        }
    }

    fun locationDenied() = mutable.update { it.copy(location = LocationState.UNAVAILABLE) }

    /** @param onInvalid le premier champ à corriger, quand la saisie est refusée. */
    fun save(onInvalid: (RestaurantInput) -> Unit = {}, onSaved: (String) -> Unit) {
        val current = mutable.value
        if (current.busy || !current.loaded) return
        when (val result = RestaurantForm.validate(current.draft)) {
            is RestaurantForm.Result.Invalid -> {
                mutable.update { it.copy(errors = result.errors, invalid = result.inputs) }
                result.inputs.firstOrNull()?.let(onInvalid)
            }
            is RestaurantForm.Result.Valid -> {
                mutable.update { it.copy(busy = true, failed = null) }
                launchSave(onFailed = { why -> mutable.update { it.copy(busy = false, failed = why) } }) {
                    val cuisine = result.fields.cuisine
                    // Le type de la fiche à l'ouverture : seul un type choisi ici peut rejoindre la liste.
                    if (Cuisines.key(cuisine) != Cuisines.key(form.initial?.cuisine.orEmpty())) cuisineRepository.add(cuisine)
                    val savedId = repository.save(id, result.fields, placeId = current.draft.placeId)
                    onSaved(savedId)
                }
            }
        }
    }
}
