package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import app.ajimi.domain.restaurant.PlaceLink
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

    /** Plats et commentaires des visites actives, pour la recherche ; les plus récents d'abord. */
    @Query(
        """
        SELECT v.restaurantId, d.name AS dish, d.comment AS dishComment, '' AS visitComment, v.dateEpochDay
            FROM dish d JOIN visit v ON d.visitId = v.id
            WHERE d.deletedAt IS NULL AND v.deletedAt IS NULL
        UNION ALL
        SELECT restaurantId, '', '', comment, dateEpochDay FROM visit WHERE deletedAt IS NULL AND comment <> ''
        ORDER BY dateEpochDay DESC
        """,
    )
    fun observeSearchTexts(): Flow<List<SearchTextRow>>

    /** Les fiches avec un lien et sans Place ID, les plus anciennes d'abord (AJI-105). */
    @Query(
        """
        SELECT id AS restaurantId, sourceUrl AS url FROM restaurant
        WHERE deletedAt IS NULL AND placeId = '' AND sourceUrl <> ''
        ORDER BY createdAt, id
        """,
    )
    fun observeWithoutPlace(): Flow<List<PlaceLink>>

    /** Tous les restos du carnet, testés ou non, pour les statistiques. */
    @Query("SELECT id, name, cuisine FROM restaurant WHERE deletedAt IS NULL")
    fun observeForStats(): Flow<List<StatRestaurantRow>>
}

/** Un plat et son commentaire, ou le commentaire d'une visite. */
data class SearchTextRow(
    val restaurantId: String,
    val dish: String,
    val dishComment: String,
    val visitComment: String,
    val dateEpochDay: Long,
)

data class StatRestaurantRow(val id: String, val name: String, val cuisine: String)
