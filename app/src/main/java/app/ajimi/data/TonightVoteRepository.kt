package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.TonightVoteDao
import app.ajimi.data.local.TonightVoteEntity
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.tonight.TonightVotes
import app.ajimi.domain.tonight.Vote
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Les votes pour ce soir (AJI-103) : chacun écrit les siens, tout le monde voit tout après la synchro. */
@Singleton
class TonightVoteRepository @Inject constructor(private val dao: TonightVoteDao, private val session: NotebookSession) {
    fun observe(evening: Long): Flow<List<Vote>> = dao.observe(evening).map { rows -> rows.map { Vote(it.memberId, it.restaurantIds) } }

    /**
     * Ajoute ou retire [restaurantId] de mes choix de la soirée.
     * @return faux si j'ai déjà fait [TonightVotes.MAX_PICKS] choix.
     */
    suspend fun toggle(restaurantId: String, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val me = session.memberId()
        val evening = TonightVotes.evening(now)
        val id = TonightVotes.idFor(evening, me)
        val before = dao.get(id)
        val picks = TonightVotes.toggle(before?.restaurantIds.orEmpty(), restaurantId) ?: return false
        val after = (before ?: TonightVoteEntity(id, me, evening)).copy(restaurantIds = picks, deletedAt = null)
        session.save(EntityType.TONIGHT_VOTE, id, before, after, TonightVoteEntity.serializer())
        return true
    }
}
