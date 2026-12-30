package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Le plafond du mois et ce qui l'entame (AJI-162). */
@Dao
interface BudgetDao {
    @Query("SELECT * FROM notebook_settings WHERE id = '${NotebookSettingsEntity.ID}'")
    fun observeSettings(): Flow<NotebookSettingsEntity?>

    @Query("SELECT * FROM notebook_settings WHERE id = '${NotebookSettingsEntity.ID}'")
    suspend fun settings(): NotebookSettingsEntity?

    /** Le total des additions du jour [first] au jour [last] compris. */
    @Query(
        """
        SELECT COALESCE(SUM(v.pricePaidCents), 0) FROM visit v JOIN restaurant r ON r.id = v.restaurantId
        WHERE v.deletedAt IS NULL AND r.deletedAt IS NULL AND v.dateEpochDay BETWEEN :first AND :last
        """,
    )
    fun observeSpent(first: Long, last: Long): Flow<Long>
}
