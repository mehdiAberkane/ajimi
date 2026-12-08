package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Photos déjà déposées sur le transport depuis ce téléphone. Propre au téléphone, jamais synchronisé. */
@Entity(tableName = "photo_upload")
data class PhotoUploadEntity(@PrimaryKey val sha256: String)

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

    @Query("SELECT DISTINCT sha256 FROM photo WHERE deletedAt IS NULL")
    suspend fun referencedHashes(): List<String>

    @Query("SELECT sha256 FROM photo_upload")
    suspend fun uploaded(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markUploaded(entity: PhotoUploadEntity)
}
