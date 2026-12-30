package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.DishWishEntity
import app.ajimi.data.local.DuplicateDao
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.local.RestaurantVerdictEntity
import app.ajimi.data.local.ThemeListItemEntity
import app.ajimi.data.local.TonightVoteEntity
import app.ajimi.domain.dish.DishWishes
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.lists.ThemeLists
import app.ajimi.domain.restaurant.DuplicateCandidate
import app.ajimi.domain.restaurant.DuplicatePair
import app.ajimi.domain.restaurant.DuplicateReason
import app.ajimi.domain.restaurant.Duplicates
import app.ajimi.domain.restaurant.RestaurantMerges
import app.ajimi.domain.tonight.TonightVotes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Deux fiches à comparer ; [suggested] : celle qu'on propose de garder, la plus remplie de visites puis la plus ancienne. */
data class DuplicateCards(val pair: DuplicatePair, val suggested: RestaurantSummary, val other: RestaurantSummary) {
    val reason: DuplicateReason get() = pair.reason
}

/** Les paires à examiner, et combien ont été écartées. */
data class DuplicateList(val pairs: List<DuplicateCards>, val dismissed: Int)

/**
 * Les fiches en double (AJI-57) : proposées, et fusionnées seulement à la demande.
 *
 * Une fusion s'écrit dans le journal comme n'importe quel changement. Elle laisse aussi une trace : ce que l'autre
 * téléphone, hors ligne, ajoute encore à la fiche retirée rejoint la fiche gardée à la synchro suivante ([follow]).
 */
@Singleton
class DuplicateRepository @Inject constructor(
    private val dao: DuplicateDao,
    private val restaurants: RestaurantDao,
    private val session: NotebookSession,
) {
    fun observe(): Flow<DuplicateList> = combine(restaurants.observeSummaries(), dao.observeVerdicts()) { cards, verdicts ->
        val byId = cards.associateBy { it.restaurant.id }
        val dismissed = verdicts.filter { !it.same && it.firstId in byId && it.secondId in byId }.map { "${it.firstId}|${it.secondId}" }
        val pairs = Duplicates.find(cards.map { it.restaurant.toCandidate() }, dismissed.toSet()).map { pair ->
            val (kept, other) = listOf(byId.getValue(pair.first), byId.getValue(pair.second))
                .sortedWith(compareByDescending<RestaurantSummary> { it.visitCount }.thenBy { it.restaurant.createdAt })
            DuplicateCards(pair, kept, other)
        }
        DuplicateList(pairs, dismissed.size)
    }.flowOn(Dispatchers.Default)

    /** « Ce ne sont pas les mêmes » : la paire n'est plus proposée, sur aucun téléphone. */
    suspend fun dismiss(pair: DuplicatePair, now: Long = System.currentTimeMillis()) =
        decide(RestaurantMerges.distinctIdFor(pair.key), pair.first, pair.second, same = false, now)

    /** Propose à nouveau les paires écartées. */
    suspend fun forgetDismissed(now: Long = System.currentTimeMillis()) {
        val dismissed = dao.observeVerdicts().first().filter { !it.same }
        if (dismissed.isEmpty()) return
        session.together { dismissed.forEach { delete(EntityType.RESTAURANT_VERDICT, it.id, now) } }
    }

    /** Vrai si la note des deux fiches réunies serait coupée. */
    fun wouldCutNote(kept: RestaurantEntity, other: RestaurantEntity): Boolean = merged(kept, other).noteCut

    /**
     * Fusionne [otherId] dans [keptId] : la fiche gardée est complétée, reçoit tout ce qui se rattache à l'autre, et
     * l'autre est supprimée. Tout ou rien.
     * @return faux si l'une des deux n'existe plus.
     */
    suspend fun merge(keptId: String, otherId: String, now: Long = System.currentTimeMillis()): Boolean {
        if (keptId == otherId) return false
        // Quitter l'écran au milieu ne doit rien changer.
        return withContext(NonCancellable) {
            session.together {
                val kept = restaurants.get(keptId) ?: return@together false
                val other = restaurants.get(otherId) ?: return@together false
                val after = merged(kept, other).let { kept.with(it.fields).copy(placeId = it.placeId) }
                session.save(EntityType.RESTAURANT, keptId, kept, after, RestaurantEntity.serializer())
                moves(otherId, keptId, now).forEach { it() }
                decide(RestaurantMerges.idFor(otherId), otherId, keptId, same = true, now)
                delete(EntityType.RESTAURANT, otherId, now)
                true
            }
        }
    }

    /**
     * Après une synchro : ce qui se rattache encore à une fiche fusionnée rejoint celle qui la remplace. Deux fusions
     * faites en sens inverse, chacune hors ligne, rétablissent l'une des deux (voir [RestaurantMerges.resolve]).
     */
    suspend fun follow(now: Long = System.currentTimeMillis()) {
        val merges = dao.observeVerdicts().first().filter { it.same }.associate { it.firstId to it.secondId }
        if (merges.isEmpty()) return
        val (targets, restore) = RestaurantMerges.resolve(merges)
        val writes = restore.map { suspend { restore(it, now) } } + targets.flatMap { (from, into) -> moves(from, into, now) }
        // Rien à écrire, le plus souvent : pas de transaction, qui demanderait une synchro de plus.
        if (writes.isNotEmpty()) withContext(NonCancellable) { session.together { writes.forEach { it() } } }
    }

    private suspend fun restore(id: String, now: Long) {
        if (dao.restaurant(id)?.deletedAt != null) {
            session.patch(EntityType.RESTAURANT, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonNull))
        }
        delete(EntityType.RESTAURANT_VERDICT, RestaurantMerges.idFor(id), now)
    }

    /** Les écritures qui font passer de [from] à [into] tout ce qui s'y rattache. Plats, photos et notes suivent leur visite. */
    private suspend fun moves(from: String, into: String, now: Long): List<suspend () -> Unit> = buildList {
        val target = mapOf("restaurantId" to JsonPrimitive(into))
        dao.visits(from).forEach { add { session.patch(EntityType.VISIT, it, target) } }
        dao.photos(from).forEach { add { session.patch(EntityType.PHOTO, it, target) } }
        dao.outings(from).forEach { add { session.patch(EntityType.OUTING, it, target) } }
        // L'id d'une envie ou d'un rangement contient celui du resto : on en écrit un autre, et on retire l'ancien.
        dao.wishes(from).forEach { wish ->
            add {
                val id = DishWishes.idFor(into, wish.name)
                val before = dao.wish(id)
                val after = (before ?: wish.copy(id = id, restaurantId = into)).copy(deletedAt = null)
                session.save(EntityType.DISH_WISH, id, before, after, DishWishEntity.serializer())
                delete(EntityType.DISH_WISH, wish.id, now)
            }
        }
        dao.listItems(from).forEach { item ->
            add {
                val id = ThemeLists.itemIdFor(item.listId, into)
                val before = dao.listItem(id)
                val after = (before ?: ThemeListItemEntity(id, item.listId, into)).copy(deletedAt = null)
                session.save(EntityType.THEME_LIST_ITEM, id, before, after, ThemeListItemEntity.serializer())
                delete(EntityType.THEME_LIST_ITEM, item.id, now)
            }
        }
        // Seulement mes votes : chacun n'écrit que les siens, l'autre téléphone fera de même.
        val evening = TonightVotes.evening(LocalDateTime.now())
        dao.votes(session.memberId(), evening).filter { from in it.restaurantIds }.forEach { vote ->
            add {
                val after = vote.copy(restaurantIds = vote.restaurantIds.map { if (it == from) into else it }.distinct())
                session.save(EntityType.TONIGHT_VOTE, vote.id, vote, after, TonightVoteEntity.serializer())
            }
        }
    }

    private suspend fun decide(id: String, first: String, second: String, same: Boolean, now: Long) {
        val before = dao.verdict(id)
        val after = (before ?: RestaurantVerdictEntity(id, createdAt = now))
            .copy(firstId = first, secondId = second, same = same, deletedAt = null)
        session.save(EntityType.RESTAURANT_VERDICT, id, before, after, RestaurantVerdictEntity.serializer())
    }

    private suspend fun delete(type: EntityType, id: String, now: Long) {
        session.patch(type, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }

    private fun merged(kept: RestaurantEntity, other: RestaurantEntity) =
        RestaurantMerges.merge(kept.fields(), kept.placeId, other.fields(), other.placeId)
}

internal fun RestaurantEntity.toCandidate() = DuplicateCandidate(id, name, sourceUrl, placeId, latitude, longitude)
