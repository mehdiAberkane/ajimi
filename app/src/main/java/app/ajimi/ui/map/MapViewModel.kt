package app.ajimi.ui.map

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.appearance.AppearanceStore
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.map.TrackFile
import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.geo.PlacePosition
import app.ajimi.domain.map.GpxTrack
import app.ajimi.domain.map.MapPins
import app.ajimi.domain.map.MapPlace
import app.ajimi.domain.map.NearbyPin
import app.ajimi.domain.map.Pin
import app.ajimi.domain.map.PinKind
import app.ajimi.domain.map.RoadTrip
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.domain.restaurant.FilterValue
import app.ajimi.domain.restaurant.Memberships
import app.ajimi.domain.restaurant.RestaurantFilter
import app.ajimi.domain.search.NotebookSearch
import app.ajimi.ui.restaurant.searchIndex
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Les épingles de ces restos. */
internal fun mapPins(items: List<RestaurantSummary>): MapPins = MapPins.of(
    items.map {
        MapPlace(
            id = it.restaurant.id,
            name = it.restaurant.name,
            latitude = it.restaurant.latitude,
            longitude = it.restaurant.longitude,
            visitCount = it.visitCount,
            average = it.averageScore,
            tags = it.restaurant.tags,
            available = it.restaurant.status.isAvailable,
            sourceUrl = it.restaurant.sourceUrl,
        )
    },
)

/**
 * Ce que la carte montre (AJI-108). [tried] : seulement les testés (`true`), seulement ceux à tester (`false`), ou tous.
 * [fields] : les mêmes filtres que sur les listes.
 */
data class MapFilter(val tried: Boolean? = null, val fields: RestaurantFilter = RestaurantFilter()) {
    val active: Boolean get() = tried != null || fields.active
}

/**
 * La carte filtrée. [shown] et [total] comptent aussi les restos sans position ; [options] : les valeurs présentes
 * parmi les restos de l'onglet choisi ; [anyPin] : faux si aucun resto du carnet n'a de position.
 */
data class MapContent(
    val pins: MapPins,
    val shown: Int,
    val total: Int,
    val options: Map<FilterField, List<FilterValue>>,
    val filter: MapFilter,
    val anyPin: Boolean,
)

/** [found] : les restos trouvés par la recherche en cours, ou `null` sans recherche. */
internal fun mapContent(lists: RestaurantLists, filter: MapFilter, found: Set<String>?, themes: Memberships = emptyMap()): MapContent {
    val all = lists.toTry + lists.tried
    val inTab = when (filter.tried) {
        null -> all
        true -> lists.tried
        false -> lists.toTry
    }
    val shown = inTab.filter { filter.fields.matches(it, themes) && (found == null || it.restaurant.id in found) }
    return MapContent(
        pins = mapPins(shown),
        shown = shown.size,
        total = all.size,
        options = FilterField.entries.associateWith { RestaurantFilter.options(inTab, it, themes) }.filterValues { it.isNotEmpty() },
        filter = filter,
        anyPin = all.any { PlacePosition.of(it.restaurant.latitude, it.restaurant.longitude, it.restaurant.sourceUrl) != null },
    )
}

/**
 * Un resto trouvé par la recherche de la carte ; [onMap] : faux s'il n'a pas de position ; [approximate] : placé grâce
 * à son lien Google Maps.
 */
data class MapHit(val id: String, val name: String, val tried: Boolean, val onMap: Boolean, val approximate: Boolean = false)

/** La virée affichée : la trace et les restos du carnet à moins de [radiusKm], du plus proche au plus éloigné. */
data class Trip(val track: GpxTrack, val radiusKm: Int, val nearby: List<NearbyPin>)

enum class TrackStatus { IDLE, READING, UNREADABLE }

enum class LocateStatus { IDLE, LOCATING, UNAVAILABLE }

/**
 * La position lue, gardée en mémoire seulement. Pas une `data class` : retrouver la même position doit recentrer.
 * @param asked demandée par le bouton : on recentre même si la carte a été bougée.
 */
class Here(val latitude: Double, val longitude: Double, val asked: Boolean)

@HiltViewModel
class MapViewModel @Inject constructor(
    restaurants: RestaurantRepository,
    themeLists: ThemeListRepository,
    private val trackFile: TrackFile,
    private val currentLocation: CurrentLocation,
    appearance: AppearanceStore,
) : ViewModel() {
    // Propres à la carte et gardés en mémoire seulement, comme les filtres des listes.
    private val filter = MutableStateFlow(MapFilter())
    private val mutableQuery = MutableStateFlow("")
    val query: StateFlow<String> = mutableQuery.asStateFlow()

    /**
     * Les restos trouvés, dans tout le carnet, par pertinence ; `null` sans recherche. L'index n'est construit que
     * pendant une recherche, comme sur les listes.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val hits: StateFlow<List<MapHit>?> = mutableQuery.map { it.isNotBlank() }.distinctUntilChanged().flatMapLatest { searching ->
        if (!searching) return@flatMapLatest flowOf(null)
        val notebook = combine(restaurants.observeLists(), restaurants.observeSearchTexts()) { lists, texts ->
            val tried = lists.tried.map { it.restaurant.id }.toSet()
            val all = lists.toTry + lists.tried
            all.associate { it.restaurant.id to it.restaurant } to (tried to searchIndex(all.map { it.restaurant }, texts))
        }
        combine(mutableQuery, notebook) { text, (byId, rest) ->
            val (tried, index) = rest
            index.find(text).mapNotNull { hit ->
                byId[hit.restaurantId]?.let {
                    val position = PlacePosition.of(it.latitude, it.longitude, it.sourceUrl)
                    MapHit(it.id, it.name, it.id in tried, position != null, position?.approximate == true)
                }
            }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** `null` tant que le carnet n'est pas lu. */
    val view: StateFlow<MapContent?> = combine(
        restaurants.observeLists(),
        filter,
        hits,
        themeLists.observeMemberships(),
    ) { lists, chosen, found, themes ->
        mapContent(lists, chosen, found?.map { it.id }?.toSet(), themes)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val pins = view.map { it?.pins }

    private val mutableFocus = MutableStateFlow<MapHit?>(null)

    /** Le resto choisi, dans la recherche ou d'un appui sur la carte : mis en avant, avec de quoi ouvrir sa fiche. */
    val focus: StateFlow<MapHit?> = mutableFocus.asStateFlow()

    fun search(text: String) {
        mutableQuery.value = text.take(NotebookSearch.QUERY_MAX)
    }

    fun focus(hit: MapHit?) {
        // Choisi à nouveau plus tard, le même resto recentre la carte.
        memory.focused = null
        mutableFocus.value = hit?.takeIf { it.onMap }
    }

    /** Une épingle touchée : elle est déjà sous les yeux, la carte ne bouge pas. */
    fun select(pin: Pin) {
        val hit = MapHit(pin.id, pin.name, pin.kind != PinKind.TO_TRY, onMap = true, approximate = pin.approximate)
        memory.focused = hit
        mutableFocus.value = hit
    }

    /** Ce que la carte retrouve quand on y revient. */
    val memory = MapMemory()
    private var opened = false

    /** Vrai une seule fois : on ne relit pas la position à chaque retour sur la carte. */
    fun firstOpening(): Boolean = !opened.also { opened = true }

    fun showTried(tried: Boolean?) = filter.update { it.copy(tried = tried) }

    fun toggleFilter(field: FilterField, key: String) = filter.update { it.copy(fields = it.fields.toggle(field, key)) }

    fun clearFilter(field: FilterField) = filter.update { it.copy(fields = it.fields.clear(field)) }

    /** Les filtres et la recherche. */
    fun clearAll() {
        filter.value = MapFilter()
        mutableQuery.value = ""
        focus(null)
    }

    private val mutableStatus = MutableStateFlow(TrackStatus.IDLE)
    val status: StateFlow<TrackStatus> = mutableStatus.asStateFlow()

    // Gardée en mémoire seulement : une trace dit où l'on habite et où l'on va.
    private val track = MutableStateFlow<GpxTrack?>(null)
    private val radius = MutableStateFlow(RoadTrip.DEFAULT_RADIUS_KM)

    private val around = combine(pins, track) { pins, track ->
        if (pins == null || track == null) null else track to RoadTrip.nearby(track, pins.pins, RoadTrip.RADII_KM.last().toDouble())
    }

    /** `null` sans trace importée. */
    val trip: StateFlow<Trip?> = combine(around, radius) { found, km ->
        found?.let { (track, nearby) -> Trip(track, km, nearby.filter { it.distanceKm <= km }) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun openTrack(uri: Uri?) {
        if (uri == null || mutableStatus.value == TrackStatus.READING) return
        mutableStatus.value = TrackStatus.READING
        viewModelScope.launch {
            val read = trackFile.read(uri)
            if (read != null) track.value = read
            mutableStatus.value = if (read == null) TrackStatus.UNREADABLE else TrackStatus.IDLE
        }
    }

    private val mutableHere = MutableStateFlow<Here?>(null)

    /** `null` tant que la position n'est pas connue. */
    val here: StateFlow<Here?> = mutableHere.asStateFlow()

    /** L'icône choisie pour sa propre position. */
    val face: StateFlow<MapFace> = appearance.appearance.map { it.mapFace }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), appearance.appearance.value.mapFace)

    private val mutableLocating = MutableStateFlow(LocateStatus.IDLE)
    val locating: StateFlow<LocateStatus> = mutableLocating.asStateFlow()
    private var asked = false

    fun hasLocationPermission() = currentLocation.hasPermission()

    fun shouldAskLocation() = currentLocation.shouldAskOnMap()

    /** Lit la position une fois. [byUser] : par le bouton ; à l'ouverture de la carte, un échec reste muet. */
    fun locate(byUser: Boolean) {
        asked = asked || byUser
        if (mutableLocating.value == LocateStatus.LOCATING) return
        mutableLocating.value = LocateStatus.LOCATING
        viewModelScope.launch {
            val found = currentLocation.get()?.let { (lat, lon) -> LatLng.of(lat, lon) }
            if (found != null) mutableHere.value = Here(found.latitude, found.longitude, asked)
            mutableLocating.value = if (found == null && asked) LocateStatus.UNAVAILABLE else LocateStatus.IDLE
            asked = false
        }
    }

    fun locationDenied() {
        mutableLocating.value = LocateStatus.UNAVAILABLE
    }

    fun setRadius(km: Int) {
        radius.value = km
    }

    fun closeTrip() {
        track.value = null
        mutableStatus.value = TrackStatus.IDLE
    }
}
