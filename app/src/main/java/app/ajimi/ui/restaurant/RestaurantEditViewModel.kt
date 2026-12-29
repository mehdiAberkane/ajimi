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
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.cuisine.Cuisines
import app.ajimi.domain.geo.Nominatim
import app.ajimi.domain.geo.Place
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** La recherche d'adresse en cours (Nominatim). */
data class AddressSearchState(
    val query: String = "",
    val busy: Boolean = false,
    val results: List<Place>? = null,
    val failed: Boolean = false,
)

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

    init {
        // Un lien partagé depuis une autre appli préremplit la fiche, à valider avant enregistrement. Il n'est là qu'une fois :
        // si Android a fermé l'app entre-temps, c'est la saisie gardée qui le rend.
        val shared = if (route.fromShare) shareInbox.consume() else null
        val restored = form.restored
        when {
            restored != null -> mutable.value = RestaurantEditState(loaded = true, draft = restored)
            id == null -> open(shared?.toDraft() ?: RestaurantDraft())
            else -> viewModelScope.launch { open(repository.get(id)?.toDraft() ?: RestaurantDraft()) }
        }
    }

    private fun open(draft: RestaurantDraft) {
        form.initial = draft
        mutable.update { it.copy(loaded = true, draft = draft) }
    }

    fun edit(change: (RestaurantDraft) -> RestaurantDraft) = mutable.update {
        it.copy(draft = change(it.draft), errors = emptySet(), invalid = emptyList())
    }

    fun openSearch() = mutable.update { state ->
        val draft = state.draft
        // On part du nom et de l'adresse déjà saisis : souvent assez pour trouver le resto.
        val query = listOf(draft.name, draft.address).filter { it.isNotBlank() }.joinToString(" ").take(Nominatim.QUERY_MAX)
        state.copy(search = AddressSearchState(query = query))
    }

    fun closeSearch() = mutable.update { it.copy(search = null) }

    fun searchQuery(query: String) = mutable.update { state ->
        state.copy(search = state.search?.copy(query = query.take(Nominatim.QUERY_MAX)))
    }

    /** Lance la recherche : seulement sur action de l'utilisateur, jamais à chaque lettre. */
    fun search() {
        val search = mutable.value.search ?: return
        if (search.busy) return
        mutable.update { it.copy(search = search.copy(busy = true, failed = false)) }
        viewModelScope.launch {
            val result = addressSearch.search(search.query)
            mutable.update { state ->
                val current = state.search ?: return@update state
                state.copy(
                    search = when (result) {
                        is AddressResult.Found -> current.copy(busy = false, results = result.places)
                        AddressResult.InvalidQuery -> current.copy(busy = false, results = emptyList())
                        AddressResult.Unavailable -> current.copy(busy = false, failed = true)
                    },
                )
            }
        }
    }

    /** Reprend l'adresse, le quartier et la position du résultat choisi (et le nom s'il est vide). */
    fun choose(place: Place) = mutable.update { state ->
        val d = state.draft
        state.copy(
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
                    val savedId = repository.save(id, result.fields)
                    onSaved(savedId)
                }
            }
        }
    }
}
