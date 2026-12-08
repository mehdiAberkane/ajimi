package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Une visite active d'un resto actif, pour les statistiques. */
data class StatVisitRow(
    val visitId: String,
    val restaurantId: String,
    val restaurantName: String,
    val cuisine: String,
    val dateEpochDay: Long,
    val pricePaidCents: Long?,
)

@Dao
interface VisitDao {
    @Query(
        """
        SELECT v.id AS visitId, v.restaurantId, r.name AS restaurantName, r.cuisine, v.dateEpochDay, v.pricePaidCents
        FROM visit v JOIN restaurant r ON r.id = v.restaurantId
        WHERE v.deletedAt IS NULL AND r.deletedAt IS NULL
        """,
    )
    fun observeAllForStats(): Flow<List<StatVisitRow>>

    /** Toutes les notes actives de visites (celles de visites supprimées sont écartées par la jointure de l'appelant). */
    @Query("SELECT * FROM rating WHERE targetType = 'visit' AND deletedAt IS NULL AND score BETWEEN 1 AND 10")
    fun observeAllVisitRatings(): Flow<List<RatingEntity>>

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
