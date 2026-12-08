package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.VisitDao
import app.ajimi.data.local.VisitEntity
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Une visite et la note de chaque membre (id du membre → note de 1 à 10). */
data class VisitWithRatings(val visit: VisitEntity, val scores: Map<String, Int>) {
    val average: Double? get() = Score.average(scores.values)
}

internal fun visitsWithRatings(visits: List<VisitEntity>, ratings: List<RatingEntity>): List<VisitWithRatings> {
    val byVisit = ratings.filter { Score.isValid(it.score) }.groupBy { it.targetId }
    return visits.map { visit ->
        VisitWithRatings(visit, byVisit[visit.id].orEmpty().associate { it.memberId to it.score })
    }
}

@Singleton
class VisitRepository @Inject constructor(
    private val dao: VisitDao,
    private val session: NotebookSession,
) {
    fun observeForRestaurant(restaurantId: String): Flow<List<VisitWithRatings>> =
        combine(dao.observeForRestaurant(restaurantId), dao.observeVisitRatings(restaurantId), ::visitsWithRatings)

    suspend fun get(id: String): VisitEntity? = dao.get(id)

    /** Crée une visite ([id] nul) ou modifie la sienne. @return son id. */
    suspend fun save(id: String?, restaurantId: String, fields: VisitFields, now: Long = System.currentTimeMillis()): String {
        val before = id?.let { dao.get(it) }
        val base = before ?: VisitEntity(id = UuidV7.generate(now), restaurantId = restaurantId, createdAt = now)
        val after = base.copy(dateEpochDay = fields.dateEpochDay, pricePaidCents = fields.pricePaidCents, comment = fields.comment)
        session.save(EntityType.VISIT, after.id, before, after, VisitEntity.serializer())
        return after.id
    }

    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.VISIT, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }

    /**
     * Ma note pour une visite ; `null` la retire. Chaque membre ne touche qu'à sa propre note :
     * son id est déduit de (visite, membre), donc les deux téléphones écrivent la même ligne.
     */
    suspend fun rate(visitId: String, score: Int?, now: Long = System.currentTimeMillis()) {
        require(score == null || Score.isValid(score)) { "Note hors de 1..10" }
        val me = session.memberId()
        val id = RatingEntity.idFor(RatingEntity.TARGET_VISIT, visitId, me)
        val before = dao.rating(id)
        val base = before ?: RatingEntity(id = id, targetType = RatingEntity.TARGET_VISIT, targetId = visitId, memberId = me)
        val after = if (score == null) {
            if (before == null || before.deletedAt != null) return
            base.copy(deletedAt = now)
        } else {
            base.copy(score = score, deletedAt = null)
        }
        session.save(EntityType.RATING, id, before, after, RatingEntity.serializer())
    }
}
