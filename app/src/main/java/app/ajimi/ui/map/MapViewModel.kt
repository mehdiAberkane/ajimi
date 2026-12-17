package app.ajimi.ui.map

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.map.TrackFile
import app.ajimi.domain.map.GpxTrack
import app.ajimi.domain.map.MapPins
import app.ajimi.domain.map.MapPlace
import app.ajimi.domain.map.NearbyPin
import app.ajimi.domain.map.RoadTrip
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Les épingles des restos du carnet, à tester comme testés. */
internal fun mapPins(lists: RestaurantLists): MapPins = MapPins.of(
    (lists.toTry + lists.tried).map {
        MapPlace(
            id = it.restaurant.id,
            name = it.restaurant.name,
            latitude = it.restaurant.latitude,
            longitude = it.restaurant.longitude,
            visitCount = it.visitCount,
            average = it.averageScore,
            tags = it.restaurant.tags,
            available = it.restaurant.status.isAvailable,
        )
    },
)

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
    private val trackFile: TrackFile,
    private val currentLocation: CurrentLocation,
) : ViewModel() {
    /** `null` tant que le carnet n'est pas lu. */
    val pins: StateFlow<MapPins?> = restaurants.observeLists()
        .map(::mapPins)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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
            val found = currentLocation.get()?.takeIf { MapPins.hasPosition(it.first, it.second) }
            if (found != null) mutableHere.value = Here(found.first, found.second, asked)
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
