package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.DishDao
import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.domain.dish.DishFields
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.visit.Score
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Un plat et la note de chaque membre (id du membre → note de 1 à 10). */
data class DishWithRatings(val dish: DishEntity, val scores: Map<String, Int>)

internal fun dishesWithRatings(dishes: List<DishEntity>, ratings: List<RatingEntity>): List<DishWithRatings> {
    val byDish = ratings.filter { Score.isValid(it.score) }.groupBy { it.targetId }
    return dishes.map { dish -> DishWithRatings(dish, byDish[dish.id].orEmpty().associate { it.memberId to it.score }) }
}

@Singleton
class DishRepository @Inject constructor(
    private val dao: DishDao,
    private val session: NotebookSession,
    private val ratings: RatingWriter,
    private val wishes: DishWishRepository,
) {
    fun observeForRestaurant(restaurantId: String): Flow<List<DishWithRatings>> =
        combine(dao.observeForRestaurant(restaurantId), dao.observeDishRatings(restaurantId), ::dishesWithRatings)

    suspend fun get(id: String): DishEntity? = dao.get(id)

    suspend fun myScore(id: String): Int? = ratings.mine(RatingEntity.TARGET_DISH, id)

    /**
     * Crée un plat ([id] nul) dans une visite, ou modifie le sien. Un plat qu'on avait envie de goûter dans ce resto
     * n'est plus une envie (AJI-98). @return son id.
     */
    suspend fun save(id: String?, visitId: String, fields: DishFields, now: Long = System.currentTimeMillis()): String = session.together {
        val before = toEdit(id, id?.let { dao.get(it) })
        val base = before ?: DishEntity(id = UuidV7.generate(now), visitId = visitId, createdAt = now)
        val after = base.copy(name = fields.name, comment = fields.comment)
        session.save(EntityType.DISH, after.id, before, after, DishEntity.serializer())
        wishes.tasted(after.visitId, after.name, now)
        after.id
    }

    suspend fun rate(id: String, score: Int?) = ratings.rate(RatingEntity.TARGET_DISH, id, score)

    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.DISH, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }
}
