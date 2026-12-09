package app.ajimi.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.local.StatRestaurantRow
import app.ajimi.data.local.StatVisitRow
import app.ajimi.data.local.VisitDao
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.stats.PersonalStats
import app.ajimi.domain.stats.PersonalStatsCalculator
import app.ajimi.domain.stats.StatRestaurant
import app.ajimi.domain.stats.StatVisit
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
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

@HiltViewModel
class StatsViewModel @Inject constructor(
    visitDao: VisitDao,
    restaurantDao: RestaurantDao,
    memberDao: MemberDao,
    observeNotebookStatus: ObserveNotebookStatus,
) : ViewModel() {
    val state: StateFlow<StatsState> = combine(
        visitDao.observeAllForStats(),
        visitDao.observeAllVisitRatings(),
        memberDao.observeActive(),
        observeNotebookStatus(),
        restaurantDao.observeForStats(),
    ) { rows, ratings, members, status, restaurants ->
        statsState(rows, ratings, members, (status as? NotebookStatus.Configured)?.memberId, LocalDate.now(), restaurants)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsState())
}
