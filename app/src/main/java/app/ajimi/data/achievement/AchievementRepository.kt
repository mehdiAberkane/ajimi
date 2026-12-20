package app.ajimi.data.achievement

import app.ajimi.data.local.AchievementDao
import app.ajimi.data.local.AchievementDishRow
import app.ajimi.data.local.AchievementVisitRow
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.domain.achievement.AchievementDish
import app.ajimi.domain.achievement.AchievementVisit
import app.ajimi.domain.achievement.Achievements
import app.ajimi.domain.achievement.Progress
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.visit.Criterion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class MemberProgress(val id: String, val name: String, val progress: List<Progress>)

/** Les succès du carnet, les miens ([me], `null` sans carnet), et ceux des autres membres. */
data class NotebookProgress(val notebook: List<Progress>, val me: MemberProgress?, val others: List<MemberProgress>)

internal fun achievementVisits(
    visits: List<AchievementVisitRow>,
    dishes: List<AchievementDishRow>,
    ratings: List<RatingEntity>,
): List<AchievementVisit> {
    fun scores(type: String) = ratings.filter { it.targetType == type }.groupBy { it.targetId }
        .mapValues { (_, list) -> list.associate { it.memberId to it.score } }

    val visitScores = scores(RatingEntity.TARGET_VISIT)
    val dishScores = scores(RatingEntity.TARGET_DISH)
    val criteria = ratings.mapNotNull { r -> Criterion.of(r.targetType)?.let { r to it } }.groupBy { (r, _) -> r.targetId }
        .mapValues { (_, list) -> list.groupBy({ (r, _) -> r.memberId }, { it.second }).mapValues { it.value.toSet() } }
    val dishesByVisit = dishes.groupBy { it.visitId }
    return visits.map { v ->
        AchievementVisit(
            restaurantId = v.restaurantId,
            restaurantName = v.restaurantName,
            cuisine = v.cuisine,
            district = v.district,
            dishes = dishesByVisit[v.visitId].orEmpty().map { AchievementDish(it.name, dishScores[it.dishId].orEmpty()) },
            scores = visitScores[v.visitId].orEmpty(),
            criteria = criteria[v.visitId].orEmpty(),
        )
    }
}

internal fun notebookProgress(visits: List<AchievementVisit>, members: List<MemberEntity>, me: String?): NotebookProgress {
    fun of(member: MemberEntity) = MemberProgress(member.id, member.name, Achievements.member(visits, member.id))
    return NotebookProgress(
        notebook = Achievements.notebook(visits, shared = members.size > 1),
        me = me?.let { of(members.firstOrNull { m -> m.id == it } ?: MemberEntity(it)) },
        others = members.filter { it.id != me }.map(::of),
    )
}

@Singleton
class AchievementRepository @Inject constructor(
    private val dao: AchievementDao,
    private val members: MemberDao,
    private val observeNotebookStatus: ObserveNotebookStatus,
    private val db: AjimiDatabase,
) {
    /**
     * Un signal à chaque écriture dans une table dont dépendent les succès, sans rien relire (AJI-91) : émet aussi au
     * début.
     */
    fun changes(): Flow<Unit> = db.invalidationTracker.createFlow(*TABLES).map { }

    fun observe(): Flow<NotebookProgress> = combine(
        combine(dao.observeVisits(), dao.observeDishes(), dao.observeRatings(), ::achievementVisits),
        members.observeActive(),
        observeNotebookStatus(),
    ) { visits, active, status ->
        notebookProgress(visits, active, (status as? NotebookStatus.Configured)?.memberId)
    }.flowOn(Dispatchers.Default)

    private companion object {
        val TABLES = arrayOf("visit", "restaurant", "dish", "rating", "member", "app_meta")
    }
}
