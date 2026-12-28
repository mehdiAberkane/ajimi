package app.ajimi.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.local.StatDishRow
import app.ajimi.data.local.StatRestaurantRow
import app.ajimi.data.local.StatVisitRow
import app.ajimi.data.local.VisitDao
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.stats.PersonalStats
import app.ajimi.domain.stats.PersonalStatsCalculator
import app.ajimi.domain.stats.StatDish
import app.ajimi.domain.stats.StatRestaurant
import app.ajimi.domain.stats.StatVisit
import app.ajimi.domain.stats.YearReview
import app.ajimi.domain.stats.YearReviewCalculator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

/** [others] : les prénoms des autres membres du carnet ; vide quand on est seul. */
data class StatsState(val loaded: Boolean = false, val stats: PersonalStats? = null, val others: List<String> = emptyList())

internal fun statsState(
    rows: List<StatVisitRow>,
    ratings: List<RatingEntity>,
    members: List<MemberEntity>,
    me: String?,
    today: LocalDate,
    restaurants: List<StatRestaurantRow> = emptyList(),
): StatsState {
    val scores = ratings.groupBy { it.targetId }.mapValues { (_, list) -> list.associate { it.memberId to it.score } }
    val visits = rows.map {
        StatVisit(it.restaurantId, it.restaurantName, it.cuisine, it.dateEpochDay, it.pricePaidCents, scores[it.visitId].orEmpty())
    }
    val others = members.filter { it.id != me }.map { it.name }
    val all = restaurants.map { StatRestaurant(it.id, it.name, it.cuisine) }
    return StatsState(true, PersonalStatsCalculator.compute(visits, me, today, all), others)
}

/** « Notre année » : les années qui ont des visites datées, et le bilan de celle choisie (la plus récente par défaut). */
data class YearReviewState(val years: List<Int> = emptyList(), val review: YearReview? = null)

internal fun yearReviewState(
    rows: List<StatVisitRow>,
    visitRatings: List<RatingEntity>,
    dishes: List<StatDishRow>,
    dishRatings: List<RatingEntity>,
    selected: Int?,
): YearReviewState {
    val scores = visitRatings.groupBy { it.targetId }.mapValues { (_, list) -> list.associate { it.memberId to it.score } }
    val visits = rows.map {
        StatVisit(it.restaurantId, it.restaurantName, it.cuisine, it.dateEpochDay, it.pricePaidCents, scores[it.visitId].orEmpty())
    }
    val years = YearReviewCalculator.years(visits)
    val year = selected?.takeIf { it in years } ?: years.firstOrNull() ?: return YearReviewState()
    val dishScores = dishRatings.groupBy { it.targetId }.mapValues { (_, list) -> list.map { it.score } }
    val statDishes = dishes.map { StatDish(it.name, it.restaurantName, it.dateEpochDay, dishScores[it.dishId].orEmpty()) }
    return YearReviewState(years, YearReviewCalculator.compute(year, visits, statDishes))
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    visitDao: VisitDao,
    restaurantDao: RestaurantDao,
    memberDao: MemberDao,
    observeNotebookStatus: ObserveNotebookStatus,
) : ViewModel() {
    // Les deux plus grosses lectures, faites une fois pour les statistiques et « Notre année » (AJI-136).
    private val visits = visitDao.observeAllForStats().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)
    private val visitRatings = visitDao.observeAllVisitRatings().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val state: StateFlow<StatsState> = combine(
        visits,
        visitRatings,
        memberDao.observeActive(),
        observeNotebookStatus(),
        restaurantDao.observeForStats(),
    ) { rows, ratings, members, status, restaurants ->
        statsState(rows, ratings, members, (status as? NotebookStatus.Configured)?.memberId, LocalDate.now(), restaurants)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsState())

    private val selectedYear = MutableStateFlow<Int?>(null)

    val year: StateFlow<YearReviewState> = combine(
        visits,
        visitRatings,
        visitDao.observeAllDishesForStats(),
        visitDao.observeAllDishRatings(),
        selectedYear,
    ) { rows, ratings, dishes, dishRatings, selected -> yearReviewState(rows, ratings, dishes, dishRatings, selected) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), YearReviewState())

    fun selectYear(year: Int) {
        selectedYear.value = year
    }
}
