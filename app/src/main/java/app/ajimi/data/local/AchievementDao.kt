package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class AchievementVisitRow(
    val visitId: String,
    val restaurantId: String,
    val restaurantName: String,
    val cuisine: String,
    val district: String,
)

data class AchievementDishRow(val dishId: String, val visitId: String, val name: String)

/** Ce dont les succès ont besoin. Les notes de visites ou de plats supprimés sont écartées à la jointure, en mémoire. */
@Dao
interface AchievementDao {
    @Query(
        """
        SELECT v.id AS visitId, v.restaurantId, r.name AS restaurantName, r.cuisine, r.district
        FROM visit v JOIN restaurant r ON r.id = v.restaurantId
        WHERE v.deletedAt IS NULL AND r.deletedAt IS NULL
        """,
    )
    fun observeVisits(): Flow<List<AchievementVisitRow>>

    @Query("SELECT id AS dishId, visitId, name FROM dish WHERE deletedAt IS NULL")
    fun observeDishes(): Flow<List<AchievementDishRow>>

    @Query("SELECT * FROM rating WHERE deletedAt IS NULL AND score BETWEEN 1 AND 10")
    fun observeRatings(): Flow<List<RatingEntity>>
}
