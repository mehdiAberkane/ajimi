package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Les fiches en double (AJI-57) : ce qu'on en a décidé, et tout ce qui se rattache à une fiche. */
@Dao
interface DuplicateDao {
    @Query("SELECT * FROM restaurant_verdict WHERE deletedAt IS NULL")
    fun observeVerdicts(): Flow<List<RestaurantVerdictEntity>>

    @Query("SELECT * FROM restaurant_verdict WHERE id = :id")
    suspend fun verdict(id: String): RestaurantVerdictEntity?

    /** La fiche, même supprimée. */
    @Query("SELECT * FROM restaurant WHERE id = :id")
    suspend fun restaurant(id: String): RestaurantEntity?

    @Query("SELECT id FROM visit WHERE restaurantId = :restaurantId AND deletedAt IS NULL")
    suspend fun visits(restaurantId: String): List<String>

    @Query("SELECT id FROM outing WHERE restaurantId = :restaurantId AND deletedAt IS NULL")
    suspend fun outings(restaurantId: String): List<String>

    /** Les photos de la fiche elle-même : celles d'une visite la suivent. */
    @Query("SELECT id FROM photo WHERE restaurantId = :restaurantId AND deletedAt IS NULL")
    suspend fun photos(restaurantId: String): List<String>

    @Query("SELECT * FROM dish_wish WHERE restaurantId = :restaurantId AND deletedAt IS NULL")
    suspend fun wishes(restaurantId: String): List<DishWishEntity>

    @Query("SELECT * FROM dish_wish WHERE id = :id")
    suspend fun wish(id: String): DishWishEntity?

    @Query("SELECT * FROM theme_list_item WHERE restaurantId = :restaurantId AND deletedAt IS NULL")
    suspend fun listItems(restaurantId: String): List<ThemeListItemEntity>

    @Query("SELECT * FROM theme_list_item WHERE id = :id")
    suspend fun listItem(id: String): ThemeListItemEntity?

    @Query("SELECT * FROM tonight_vote WHERE memberId = :memberId AND evening >= :fromEvening AND deletedAt IS NULL")
    suspend fun votes(memberId: String, fromEvening: Long): List<TonightVoteEntity>
}
