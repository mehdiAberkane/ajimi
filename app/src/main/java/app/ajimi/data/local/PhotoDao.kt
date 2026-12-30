package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import app.ajimi.domain.photo.Memory
import kotlinx.coroutines.flow.Flow

/**
 * Photos qui ne servent plus, en attente d'effacement depuis [since] (AJI-45).
 * Propre au téléphone, jamais synchronisé.
 */
@Entity(tableName = "photo_waiting")
data class PhotoWaitingEntity(@PrimaryKey val sha256: String, val since: Long)

@Dao
interface PhotoDao {
    @Query(
        """
        SELECT p.* FROM photo p JOIN visit v ON p.visitId = v.id
        WHERE v.restaurantId = :restaurantId AND v.deletedAt IS NULL AND p.deletedAt IS NULL
        ORDER BY p.createdAt
        """,
    )
    fun observeForRestaurant(restaurantId: String): Flow<List<PhotoEntity>>

    /** Celles de la fiche elle-même, sans visite (AJI-160). */
    @Query("SELECT * FROM photo WHERE restaurantId = :restaurantId AND deletedAt IS NULL ORDER BY createdAt")
    fun observeOfPlace(restaurantId: String): Flow<List<PhotoEntity>>

    /** Toutes les photos à montrer, visites et fiches (AJI-159) : de quoi les ranger, sans lire ni visites ni fichiers. */
    @Query(
        """
        SELECT p.id, p.sha256, CASE WHEN p.restaurantId <> '' THEN '' ELSE p.visitId END AS visitId, r.id AS restaurantId,
            r.name AS restaurantName, CASE WHEN p.restaurantId <> '' THEN p.createdAt / 86400000 ELSE v.dateEpochDay END AS epochDay,
            CASE WHEN p.restaurantId <> '' THEN NULL ELSE v.visitYear END AS year
        FROM photo p LEFT JOIN visit v ON v.id = p.visitId AND v.deletedAt IS NULL
            JOIN restaurant r ON r.id = CASE WHEN p.restaurantId <> '' THEN p.restaurantId ELSE v.restaurantId END
        WHERE p.deletedAt IS NULL AND r.deletedAt IS NULL
        ORDER BY p.createdAt
        """,
    )
    fun observeMemories(): Flow<List<Memory>>

    /** Les photos qui servent encore. Une visite ou un resto pas encore reçu ne compte pas comme supprimé. */
    @Query("SELECT DISTINCT p.sha256 $STILL_USED")
    suspend fun referencedHashes(): List<String>

    /** Toutes celles dont parle le journal, retirées comprises : elles peuvent revenir de la corbeille. */
    @Query("SELECT DISTINCT sha256 FROM photo")
    suspend fun knownHashes(): List<String>

    /** Les photos connues dont plus rien ne se sert. */
    @Query("SELECT sha256 FROM photo EXCEPT SELECT p.sha256 $STILL_USED")
    suspend fun removedHashes(): List<String>

    @Query("SELECT * FROM photo_waiting")
    suspend fun waiting(): List<PhotoWaitingEntity>

    @Query("DELETE FROM photo_waiting")
    suspend fun clearWaiting()

    @Insert
    suspend fun insertWaiting(entities: List<PhotoWaitingEntity>)

    @Transaction
    suspend fun replaceWaiting(entities: List<PhotoWaitingEntity>) {
        clearWaiting()
        insertWaiting(entities)
    }

    companion object {
        const val STILL_USED = """
            FROM photo p LEFT JOIN visit v ON v.id = p.visitId 
                LEFT JOIN restaurant r ON r.id = CASE WHEN p.restaurantId <> '' THEN p.restaurantId ELSE v.restaurantId END
            WHERE p.deletedAt IS NULL AND v.deletedAt IS NULL AND r.deletedAt IS NULL
        """
    }
}
