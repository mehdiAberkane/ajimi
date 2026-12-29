package app.ajimi.ui.nearby

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.geo.Nearby
import app.ajimi.domain.geo.NearbyCandidate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** Où en est la position du téléphone. */
enum class Locating { WAITING, IN_PROGRESS, FOUND, UNAVAILABLE, DENIED }

/** Un resto à tester proche, avec sa distance. */
data class NearbyRow(val summary: RestaurantSummary, val distanceKm: Double, val approximate: Boolean)

data class NearbyState(
    val locating: Locating = Locating.WAITING,
    val radiusKm: Int = Nearby.DEFAULT_RADIUS_KM,
    val rows: List<NearbyRow> = emptyList(),
    /** Restos à tester qu'on ne sait pas placer : ni position, ni lien Google Maps qui en contienne une. */
    val withoutPosition: Int = 0,
)

/** Les restos à tester encore ouverts, autour de [here], du plus proche au plus loin. */
internal fun nearbyState(
    toTry: List<RestaurantSummary>,
    here: LatLng?,
    locating: Locating,
    radiusKm: Int,
    today: LocalDate = LocalDate.now(),
): NearbyState {
    if (here == null) return NearbyState(locating, radiusKm)
    val open = toTry.filter { it.restaurant.isAvailable(today) }
    val byId = open.associateBy { it.restaurant.id }
    val list = Nearby.around(
        here,
        open.map { NearbyCandidate(it.restaurant.id, it.restaurant.latitude, it.restaurant.longitude, it.restaurant.sourceUrl) },
        radiusKm,
    )
    return NearbyState(
        locating = locating,
        radiusKm = radiusKm,
        rows = list.results.map { NearbyRow(byId.getValue(it.id), it.distanceKm, it.approximate) },
        withoutPosition = list.withoutPosition,
    )
}

/** « Autour de moi » (AJI-15) : la position est lue une fois à l'ouverture, puis sur « Actualiser ». */
@HiltViewModel
class NearbyViewModel @Inject constructor(repository: RestaurantRepository, private val location: CurrentLocation) : ViewModel() {
    private val here = MutableStateFlow<LatLng?>(null)
    private val locating = MutableStateFlow(Locating.WAITING)
    private val radius = MutableStateFlow(Nearby.DEFAULT_RADIUS_KM)

    val state: StateFlow<NearbyState> = combine(repository.observeLists(), here, locating, radius) { lists, at, step, km ->
        nearbyState(lists.toTry, at, step, km)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NearbyState())

    fun hasPermission(): Boolean = location.hasPermission()

    fun denied() {
        locating.value = Locating.DENIED
    }

    fun locate() {
        if (locating.value == Locating.IN_PROGRESS) return
        locating.value = Locating.IN_PROGRESS
        viewModelScope.launch {
            val found = location.get()?.let { (lat, lon) -> LatLng.of(lat, lon) }
            if (found != null) here.value = found
            locating.value = if (found != null) Locating.FOUND else Locating.UNAVAILABLE
        }
    }

    fun setRadius(km: Int) {
        if (km in Nearby.RADII_KM) radius.value = km
    }
}
