package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Un resto avec ce que les listes en montrent : ses visites et la moyenne des notes des membres. */
data class RestaurantSummary(
    @Embedded val restaurant: RestaurantEntity,
    val visitCount: Int,
    /** Moyenne sur 10 des notes données aux visites, tous membres confondus ; `null` sans note. */
    val averageScore: Double?,
    val lastVisitEpochDay: Long?,
)

@Dao
interface RestaurantDao {
    @Query(
        """
        SELECT r.*,
            (SELECT COUNT(*) FROM visit v WHERE v.restaurantId = r.id AND v.deletedAt IS NULL) AS visitCount,
            (SELECT AVG(rt.score) FROM rating rt JOIN visit v ON rt.targetId = v.id
                WHERE v.restaurantId = r.id AND v.deletedAt IS NULL AND rt.deletedAt IS NULL
                AND rt.targetType = 'visit' AND rt.score BETWEEN 1 AND 10) AS averageScore,
            (SELECT MAX(v.dateEpochDay) FROM visit v WHERE v.restaurantId = r.id AND v.deletedAt IS NULL) AS lastVisitEpochDay
        FROM restaurant r
        WHERE r.deletedAt IS NULL
        ORDER BY r.createdAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<RestaurantSummary>>

    @Query("SELECT * FROM restaurant WHERE id = :id AND deletedAt IS NULL")
    fun observe(id: String): Flow<RestaurantEntity?>

    @Query("SELECT * FROM restaurant WHERE id = :id AND deletedAt IS NULL")
    suspend fun get(id: String): RestaurantEntity?

    /** Tous les restos du carnet, testés ou non, pour les statistiques. */
    @Query("SELECT id, name, cuisine FROM restaurant WHERE deletedAt IS NULL")
    fun observeForStats(): Flow<List<StatRestaurantRow>>
}

data class StatRestaurantRow(val id: String, val name: String, val cuisine: String)
