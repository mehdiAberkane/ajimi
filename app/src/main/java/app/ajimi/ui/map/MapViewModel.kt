package app.ajimi.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.domain.map.MapPins
import app.ajimi.domain.map.MapPlace
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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
        )
    },
)

@HiltViewModel
class MapViewModel @Inject constructor(restaurants: RestaurantRepository) : ViewModel() {
    /** `null` tant que le carnet n'est pas lu. */
    val pins: StateFlow<MapPins?> = restaurants.observeLists()
        .map(::mapPins)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
