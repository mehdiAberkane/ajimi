package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VisitDao {
    @Query("SELECT * FROM visit WHERE restaurantId = :restaurantId AND deletedAt IS NULL ORDER BY dateEpochDay DESC, createdAt DESC")
    fun observeForRestaurant(restaurantId: String): Flow<List<VisitEntity>>

    /** Les notes actives des visites actives d'un resto. */
    @Query(
        """
        SELECT rt.* FROM rating rt JOIN visit v ON rt.targetId = v.id
        WHERE v.restaurantId = :restaurantId AND v.deletedAt IS NULL
            AND rt.targetType = 'visit' AND rt.deletedAt IS NULL
        """,
    )
    fun observeVisitRatings(restaurantId: String): Flow<List<RatingEntity>>

    @Query("SELECT * FROM visit WHERE id = :id AND deletedAt IS NULL")
    suspend fun get(id: String): VisitEntity?

    /** Y compris une note retirée, pour pouvoir la redonner. */
    @Query("SELECT * FROM rating WHERE id = :id")
    suspend fun rating(id: String): RatingEntity?
}
