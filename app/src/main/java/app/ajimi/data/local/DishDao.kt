package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DishDao {
    /** Les plats des visites actives d'un resto, des visites les plus récentes aux plus anciennes. */
    @Query(
        """
        SELECT d.* FROM dish d JOIN visit v ON d.visitId = v.id
        WHERE v.restaurantId = :restaurantId AND v.deletedAt IS NULL AND d.deletedAt IS NULL
        ORDER BY $VISIT_SORT_DAY DESC, v.createdAt DESC, d.createdAt
        """,
    )
    fun observeForRestaurant(restaurantId: String): Flow<List<DishEntity>>

    @Query(
        """
        SELECT rt.* FROM rating rt JOIN dish d ON rt.targetId = d.id JOIN visit v ON d.visitId = v.id
        WHERE v.restaurantId = :restaurantId AND v.deletedAt IS NULL AND d.deletedAt IS NULL
            AND rt.targetType = 'dish' AND rt.deletedAt IS NULL
        """,
    )
    fun observeDishRatings(restaurantId: String): Flow<List<RatingEntity>>

    @Query("SELECT * FROM dish WHERE id = :id AND deletedAt IS NULL")
    suspend fun get(id: String): DishEntity?
}
