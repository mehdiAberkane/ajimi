package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import app.ajimi.domain.lists.ThemeList
import kotlinx.coroutines.flow.Flow

/** Un resto rangé dans une liste active. */
data class ThemeListMembership(val restaurantId: String, val listId: String, val name: String)

/** Les listes thématiques (AJI-100) et les restos qu'elles rangent. */
@Dao
interface ThemeListDao {
    /** Les listes actives, avec leur nombre de restos actifs. */
    @Query(
        """
        SELECT l.id, l.name, (
            SELECT COUNT(*) FROM theme_list_item i JOIN restaurant r ON r.id = i.restaurantId
            WHERE i.listId = l.id AND i.deletedAt IS NULL AND r.deletedAt IS NULL
        ) AS count
        FROM theme_list l WHERE l.deletedAt IS NULL
        """,
    )
    fun observeLists(): Flow<List<ThemeList>>

    /** Chaque resto actif rangé dans une liste active. */
    @Query(
        """
        SELECT i.restaurantId, l.id AS listId, l.name FROM theme_list_item i
        JOIN theme_list l ON l.id = i.listId JOIN restaurant r ON r.id = i.restaurantId
        WHERE i.deletedAt IS NULL AND l.deletedAt IS NULL AND r.deletedAt IS NULL
        """,
    )
    fun observeMemberships(): Flow<List<ThemeListMembership>>

    @Query("SELECT * FROM theme_list WHERE id = :id")
    suspend fun list(id: String): ThemeListEntity?

    /** Les liens d'un resto, supprimés compris : on les rétablit plutôt que d'en créer d'autres. */
    @Query("SELECT * FROM theme_list_item WHERE restaurantId = :restaurantId")
    suspend fun itemsFor(restaurantId: String): List<ThemeListItemEntity>
}
