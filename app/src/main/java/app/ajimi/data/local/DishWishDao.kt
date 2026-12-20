package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Les envies de plats (AJI-98). */
@Dao
interface DishWishDao {
    @Query("SELECT * FROM dish_wish WHERE restaurantId = :restaurantId AND deletedAt IS NULL ORDER BY createdAt, name")
    fun observeForRestaurant(restaurantId: String): Flow<List<DishWishEntity>>

    @Query("SELECT * FROM dish_wish WHERE id = :id")
    suspend fun get(id: String): DishWishEntity?

    /** Le resto d'une visite, pour retirer l'envie d'un plat qu'on vient d'y noter. */
    @Query("SELECT restaurantId FROM visit WHERE id = :visitId")
    suspend fun restaurantOfVisit(visitId: String): String?
}
