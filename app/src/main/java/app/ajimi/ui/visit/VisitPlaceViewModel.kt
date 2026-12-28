package app.ajimi.ui.visit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.AppShortcuts
import app.ajimi.data.OutingRepository
import app.ajimi.data.RestaurantRepository
import app.ajimi.domain.text.TextKey
import app.ajimi.ui.outing.RestaurantChoice
import app.ajimi.ui.outing.suggest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

/** Pourquoi un resto est proposé en premier. */
enum class PlaceHint { TODAY, LAST_OPENED }

data class VisitPlace(val choice: RestaurantChoice, val hint: PlaceHint? = null)

/** Sans recherche : le resto de la sortie du jour, le dernier ouvert, puis tous par ordre alphabétique. */
internal fun visitPlaces(all: List<RestaurantChoice>, today: List<String>, last: String?, query: String): List<VisitPlace> {
    if (query.isNotBlank()) return suggest(all, query, max = 50).map { VisitPlace(it) }
    val byId = all.associateBy { it.id }
    val first = (today.map { it to PlaceHint.TODAY } + listOfNotNull(last).map { it to PlaceHint.LAST_OPENED })
        .distinctBy { it.first }
        .mapNotNull { (id, hint) -> byId[id]?.let { VisitPlace(it, hint) } }
    val shown = first.map { it.choice.id }.toSet()
    return first + all.filter { it.id !in shown }.sortedBy { TextKey.of(it.name) }.map { VisitPlace(it) }
}

@HiltViewModel
class VisitPlaceViewModel @Inject constructor(restaurants: RestaurantRepository, outings: OutingRepository, shortcuts: AppShortcuts) :
    ViewModel() {
    var query by mutableStateOf("")

    private val all = restaurants.observeLists().map { lists ->
        (lists.toTry + lists.tried).map { RestaurantChoice(it.restaurant.id, it.restaurant.name) }
    }
    private val today = LocalDate.now().let { day -> outings.observeBetween(day, day) }.map { rows -> rows.map { it.outing.restaurantId } }

    /** `null` : pas encore lu. */
    val places: StateFlow<List<VisitPlace>?> = combine(all, today, shortcuts.last, snapshotFlow { query }, ::visitPlaces)
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
