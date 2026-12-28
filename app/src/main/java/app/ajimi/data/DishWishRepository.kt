package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.DishWishDao
import app.ajimi.data.local.DishWishEntity
import app.ajimi.domain.dish.DishWishes
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.text.TextKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Les plats à goûter la prochaine fois (AJI-98), partagés par le carnet. */
@Singleton
class DishWishRepository @Inject constructor(private val dao: DishWishDao, private val session: NotebookSession) {
    fun observe(restaurantId: String): Flow<List<DishWishEntity>> = dao.observeForRestaurant(restaurantId)

    /** Les envies du resto de la visite [visitId]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeForVisit(visitId: String): Flow<List<DishWishEntity>> =
        flow { emit(dao.restaurantOfVisit(visitId)) }.flatMapLatest { it?.let(::observe) ?: flowOf(emptyList()) }

    /** @return faux si le nom est invalide. Une envie déjà là n'est pas doublée ; une envie retirée revient. */
    suspend fun add(restaurantId: String, rawName: String, now: Long = System.currentTimeMillis()): Boolean {
        val name = DishWishes.clean(rawName) ?: return false
        if (named(restaurantId, name) != null) return true
        // L'id tiré du nom peut être celui d'un autre plat, écrit avant AJI-141 : le nouveau en prend un autre.
        val derived = DishWishes.idFor(restaurantId, name)
        val before = dao.get(derived)?.takeIf { it.deletedAt != null }
        val id = if (before == null && dao.get(derived) != null) UuidV7.generate(now) else derived
        val after = (before ?: DishWishEntity(id = id, restaurantId = restaurantId, createdAt = now)).copy(name = name, deletedAt = null)
        session.save(EntityType.DISH_WISH, id, before, after, DishWishEntity.serializer())
        return true
    }

    suspend fun remove(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.DISH_WISH, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }

    /** Le plat [dishName] vient d'être noté dans la visite [visitId] : son envie, s'il y en avait une, est exaucée. */
    suspend fun tasted(visitId: String, dishName: String, now: Long = System.currentTimeMillis()) {
        val restaurantId = dao.restaurantOfVisit(visitId) ?: return
        val name = DishWishes.clean(dishName) ?: return
        named(restaurantId, name)?.let { remove(it.id, now) }
    }

    /** L'envie en cours qui porte ce nom : son id peut dater d'une autre façon de comparer les noms (AJI-141). */
    private suspend fun named(restaurantId: String, name: String): DishWishEntity? =
        dao.observeForRestaurant(restaurantId).first().firstOrNull { TextKey.of(it.name) == TextKey.of(name) }
}
