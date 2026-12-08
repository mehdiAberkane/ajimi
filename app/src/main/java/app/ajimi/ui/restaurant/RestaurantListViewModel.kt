package app.ajimi.ui.restaurant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.PersonRepository
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.local.PersonSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class RestaurantListState(
    val lists: RestaurantLists,
    /** Les personnes avec qui on a déjà fait au moins une visite : les choix du filtre. */
    val people: List<PersonSummary>,
    val withPerson: PersonSummary?,
)

/** Garde seulement les restos testés où on est allés avec la personne choisie. */
internal fun filterTried(lists: RestaurantLists, restaurantIds: Set<String>?): RestaurantLists =
    if (restaurantIds == null) lists else lists.copy(tried = lists.tried.filter { it.restaurant.id in restaurantIds })

@HiltViewModel
class RestaurantListViewModel @Inject constructor(
    repository: RestaurantRepository,
    persons: PersonRepository,
) : ViewModel() {
    private val withPersonId = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val filterIds = withPersonId.flatMapLatest { id ->
        if (id == null) flowOf(null) else persons.observeRestaurantIds(id)
    }

    /** `null` tant que la base n'a pas répondu, pour ne pas afficher « vide » une fraction de seconde. */
    val state: StateFlow<RestaurantListState?> = combine(
        repository.observeLists(),
        persons.observeAll(),
        withPersonId,
        filterIds,
    ) { lists, people, personId, ids ->
        val withPeople = people.filter { it.visitCount > 0 }
        RestaurantListState(
            lists = filterTried(lists, ids?.toSet()),
            people = withPeople,
            withPerson = people.firstOrNull { it.id == personId },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun filterWith(personId: String?) {
        withPersonId.value = personId
    }
}
