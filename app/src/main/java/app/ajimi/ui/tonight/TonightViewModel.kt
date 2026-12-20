package app.ajimi.ui.tonight

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.PersonRepository
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.RestaurantPerson
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.lists.ThemeList
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.Status
import app.ajimi.domain.tonight.Tonight
import app.ajimi.domain.tonight.TonightFilter
import app.ajimi.domain.visit.Criterion
import app.ajimi.ui.restaurant.Memberships
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class TonightState(
    val filter: TonightFilter = TonightFilter(),
    val districts: List<String> = emptyList(),
    val cuisines: List<String> = emptyList(),
    val people: List<PersonSummary> = emptyList(),
    /** Les listes thématiques qui rangent au moins un resto (AJI-100). */
    val lists: List<ThemeList> = emptyList(),
    /** Les critères notés au moins une fois dans le carnet. */
    val criteria: List<Criterion> = emptyList(),
    val results: List<Candidate> = emptyList(),
    val total: Int = 0,
    /** Le resto tiré au sort, s'il fait toujours partie des résultats. */
    val picked: Candidate? = null,
)

internal fun candidates(
    lists: RestaurantLists,
    links: List<RestaurantPerson>,
    criteria: Map<String, Map<Criterion, Double>> = emptyMap(),
    themes: Memberships = emptyMap(),
): List<Candidate> {
    val people = links.groupBy({ it.restaurantId }, { it.personId })
    return (lists.toTry + lists.tried).map { s ->
        val r = s.restaurant
        Candidate(
            r.id, r.name, r.district, r.cuisine, r.priceLevel, s.visitCount, s.averageScore, people[r.id].orEmpty().toSet(),
            hours = OpeningHours.parse(r.openingHours),
            criteria = criteria[r.id].orEmpty(),
            available = r.status.isAvailable,
            listIds = themes[r.id].orEmpty().map { it.listId }.toSet(),
        )
    }
}

@HiltViewModel
class TonightViewModel @Inject constructor(
    restaurants: RestaurantRepository,
    persons: PersonRepository,
    visits: VisitRepository,
    themeLists: ThemeListRepository,
) : ViewModel() {
    private val filter = MutableStateFlow(TonightFilter())
    private val pickedId = MutableStateFlow<String?>(null)

    private val all = combine(
        restaurants.observeLists(),
        persons.observeRestaurantPeople(),
        visits.observeCriterionAverages(),
        themeLists.observeMemberships(),
        ::candidates,
    )

    val state: StateFlow<TonightState> = combine(
        all,
        persons.observeAll(),
        filter,
        pickedId,
        themeLists.observeLists(),
    ) { all, people, f, picked, lists ->
        val results = Tonight.filter(all, f)
        TonightState(
            filter = f,
            districts = Tonight.choices(all.map { it.district }),
            cuisines = Tonight.choices(all.map { it.cuisine }),
            people = people.filter { it.visitCount > 0 },
            lists = lists.filter { it.count > 0 || it.id in f.lists },
            criteria = Criterion.entries.filter { c -> c in f.criteria || all.any { c in it.criteria } },
            results = results,
            total = all.size,
            picked = results.firstOrNull { it.id == picked },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TonightState())

    private fun change(block: (TonightFilter) -> TonightFilter) {
        filter.update(block)
        pickedId.value = null
    }

    fun toggleDistrict(value: String) = change { f -> f.copy(districts = f.districts.toggle(value)) }
    fun toggleCuisine(value: String) = change { f -> f.copy(cuisines = f.cuisines.toggle(value)) }
    fun maxPrice(value: Int?) = change { it.copy(maxPrice = value) }
    fun status(value: Status) = change { it.copy(status = value) }
    fun withPerson(id: String?) = change { it.copy(withPerson = id) }
    fun toggleOpenNow() = change { it.copy(openNow = !it.openNow) }
    fun toggleList(id: String) = change { f -> f.copy(lists = f.lists.toggle(id)) }
    fun toggleCriterion(value: Criterion) = change { f -> f.copy(criteria = f.criteria.toggle(value)) }
    fun reset() = change { TonightFilter() }

    /** « Au hasard » : un autre resto à chaque appui, tant qu'il y a le choix. */
    fun pick() {
        pickedId.value = Tonight.pick(state.value.results, previous = pickedId.value)?.id
    }

    private fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value
}
