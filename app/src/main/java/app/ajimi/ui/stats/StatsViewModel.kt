package app.ajimi.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.BudgetRepository
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.PersonDao
import app.ajimi.data.local.PersonNameRow
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.local.StatDishRow
import app.ajimi.data.local.StatRestaurantRow
import app.ajimi.data.local.StatVisitRow
import app.ajimi.data.local.VisitDao
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.stats.MonthlyCap
import app.ajimi.domain.stats.PersonalStats
import app.ajimi.domain.stats.PersonalStatsCalculator
import app.ajimi.domain.stats.StatDish
import app.ajimi.domain.stats.StatRestaurant
import app.ajimi.domain.stats.StatVisit
import app.ajimi.domain.stats.YearComparison
import app.ajimi.domain.stats.YearReview
import app.ajimi.domain.stats.YearReviewCalculator
import app.ajimi.domain.visit.InvitationCount
import app.ajimi.domain.visit.Invitations
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** [others] : les prénoms des autres membres du carnet ; vide quand on est seul. */
data class StatsState(
    val loaded: Boolean = false,
    val stats: PersonalStats? = null,
    val others: List<String> = emptyList(),
    /** Qui a invité, combien de fois (AJI-102). */
    val invitations: List<InvitationCount> = emptyList(),
)

/** Les visites avec leurs notes par membre, pour les statistiques et pour « Notre année ». */
private fun statVisits(rows: List<StatVisitRow>, ratings: List<RatingEntity>, members: Int = 0): List<StatVisit> {
    val scores = ratings.groupBy { it.targetId }.mapValues { (_, list) -> list.associate { it.memberId to it.score } }
    return rows.map {
        // Sans nombre saisi, on compte comme l'écran d'une visite : les membres du carnet, plus « avec qui ».
        val party = it.partySize ?: (members + it.people).takeIf { count -> count > 0 }
        StatVisit(
            it.restaurantId,
            it.restaurantName,
            it.cuisine,
            it.dateEpochDay,
            it.pricePaidCents,
            scores[it.visitId].orEmpty(),
            party,
            it.visitYear,
        )
    }
}

internal fun statsState(
    rows: List<StatVisitRow>,
    ratings: List<RatingEntity>,
    members: List<MemberEntity>,
    me: String?,
    today: LocalDate,
    restaurants: List<StatRestaurantRow> = emptyList(),
    persons: List<PersonNameRow> = emptyList(),
): StatsState {
    val visits = statVisits(rows, ratings, members.size)
    val others = members.filter { it.id != me }.map { it.name }
    val all = restaurants.map { StatRestaurant(it.id, it.name, it.cuisine) }
    val names = members.associate { it.id to it.name } + persons.associate { it.id to it.name }
    return StatsState(
        true,
        PersonalStatsCalculator.compute(visits, me, today, all),
        others,
        Invitations.tally(rows.map { it.invitedBy }, names, me),
    )
}

/** « Notre année » : les années qui ont des visites datées, et le bilan de celle choisie (la plus récente par défaut). */
data class YearReviewState(
    val years: List<Int> = emptyList(),
    val review: YearReview? = null,
    val comparison: YearComparison = YearComparison(),
)

internal fun yearReviewState(
    rows: List<StatVisitRow>,
    visitRatings: List<RatingEntity>,
    dishes: List<StatDishRow>,
    dishRatings: List<RatingEntity>,
    selected: Int?,
): YearReviewState {
    val visits = statVisits(rows, visitRatings)
    val years = YearReviewCalculator.years(visits)
    val year = selected?.takeIf { it in years } ?: years.firstOrNull() ?: return YearReviewState()
    val dishScores = dishRatings.groupBy { it.targetId }.mapValues { (_, list) -> list.map { it.score } }
    val statDishes = dishes.map { StatDish(it.name, it.restaurantName, it.dateEpochDay, dishScores[it.dishId].orEmpty(), it.visitYear) }
    return YearReviewState(years, YearReviewCalculator.compute(year, visits, statDishes), YearReviewCalculator.compare(visits))
}

@HiltViewModel
class StatsViewModel @Inject constructor(
    visitDao: VisitDao,
    restaurantDao: RestaurantDao,
    memberDao: MemberDao,
    personDao: PersonDao,
    observeNotebookStatus: ObserveNotebookStatus,
    private val budget: BudgetRepository,
) : ViewModel() {
    /** Le plafond du mois ; `null` tant qu'il n'y en a pas. */
    val cap: StateFlow<MonthlyCap?> = budget.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setCap(cents: Long?) {
        viewModelScope.launch { budget.setCap(cents) }
    }

    // Les deux plus grosses lectures, faites une fois pour les statistiques et « Notre année » (AJI-136).
    private val visits = visitDao.observeAllForStats().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)
    private val visitRatings = visitDao.observeAllVisitRatings().shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val state: StateFlow<StatsState> = combine(
        visits,
        visitRatings,
        combine(memberDao.observeActive(), personDao.observeNames(), ::Pair),
        observeNotebookStatus(),
        restaurantDao.observeForStats(),
    ) { rows, ratings, (members, persons), status, restaurants ->
        val me = (status as? NotebookStatus.Configured)?.memberId
        statsState(rows, ratings, members, me, LocalDate.now(), restaurants, persons)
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
