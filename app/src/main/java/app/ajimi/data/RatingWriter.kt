package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.VisitDao
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.visit.Score
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Les notes des membres, pour une visite ou un plat. Chaque membre ne touche qu'à sa propre note :
 * son id est déduit de (cible, membre), donc les deux téléphones écrivent chacun leur ligne.
 */
@Singleton
class RatingWriter @Inject constructor(
    private val dao: VisitDao,
    private val session: NotebookSession,
) {
    /** Ma note pour [targetId] ; `null` la retire. */
    suspend fun rate(targetType: String, targetId: String, score: Int?, now: Long = System.currentTimeMillis()) {
        require(score == null || Score.isValid(score)) { "Note hors de 1..10" }
        val me = session.memberId()
        val id = RatingEntity.idFor(targetType, targetId, me)
        val before = dao.rating(id)
        val base = before ?: RatingEntity(id = id, targetType = targetType, targetId = targetId, memberId = me)
        val after = if (score == null) {
            if (before == null || before.deletedAt != null) return
            base.copy(deletedAt = now)
        } else {
            base.copy(score = score, deletedAt = null)
        }
        session.save(EntityType.RATING, id, before, after, RatingEntity.serializer())
    }

    /** Ma note actuelle pour [targetId], ou `null`. */
    suspend fun mine(targetType: String, targetId: String): Int? {
        val rating = dao.rating(RatingEntity.idFor(targetType, targetId, session.memberId()))
        return rating?.takeIf { it.deletedAt == null && Score.isValid(it.score) }?.score
    }
}
