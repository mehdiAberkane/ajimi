package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import app.ajimi.domain.cuisine.CuisineRow
import app.ajimi.domain.cuisine.CuisineUse
import kotlinx.coroutines.flow.Flow

/** Les types de cuisine enregistrés, et ceux que portent les restos. */
@Dao
interface CuisineDao {
    /** Y compris les types supprimés : ils masquent ceux de la liste de départ. */
    @Query("SELECT id, name, deletedAt IS NOT NULL AS deleted FROM cuisine")
    fun observeRows(): Flow<List<CuisineRow>>

    @Query("SELECT id AS restaurantId, cuisine FROM restaurant WHERE deletedAt IS NULL AND cuisine <> ''")
    fun observeUses(): Flow<List<CuisineUse>>

    @Query("SELECT * FROM cuisine WHERE id = :id")
    suspend fun get(id: String): CuisineEntity?
}
