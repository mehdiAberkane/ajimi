package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Une sortie et le nom de son resto (vide s'il n'y en a pas, ou s'il a été supprimé). */
data class OutingRow(
    @Embedded val outing: OutingEntity,
    val restaurantName: String?,
)

@Dao
interface OutingDao {
    @Query(
        """
        SELECT o.*, r.name AS restaurantName FROM outing o
        LEFT JOIN restaurant r ON r.id = o.restaurantId AND r.deletedAt IS NULL
        WHERE o.deletedAt IS NULL AND o.dateEpochDay BETWEEN :fromDay AND :toDay
        ORDER BY o.dateEpochDay, o.minuteOfDay
        """,
    )
    fun observeBetween(fromDay: Long, toDay: Long): Flow<List<OutingRow>>

    /** Les sorties à rappeler : celles d'aujourd'hui et après, avec un rappel. */
    @Query(
        """
        SELECT o.*, r.name AS restaurantName FROM outing o
        LEFT JOIN restaurant r ON r.id = o.restaurantId AND r.deletedAt IS NULL
        WHERE o.deletedAt IS NULL AND o.dateEpochDay >= :fromDay
        ORDER BY o.dateEpochDay, o.minuteOfDay
        """,
    )
    fun observeFrom(fromDay: Long): Flow<List<OutingRow>>

    @Query("SELECT * FROM outing WHERE id = :id")
    suspend fun get(id: String): OutingEntity?

    @Query(
        """
        SELECT o.*, r.name AS restaurantName FROM outing o
        LEFT JOIN restaurant r ON r.id = o.restaurantId AND r.deletedAt IS NULL
        WHERE o.id = :id
        """,
    )
    suspend fun row(id: String): OutingRow?
}
