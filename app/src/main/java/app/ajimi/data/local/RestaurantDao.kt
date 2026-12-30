package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Query
import app.ajimi.domain.restaurant.ListedRestaurant
import app.ajimi.domain.restaurant.PlaceLink
import kotlinx.coroutines.flow.Flow

/** Un resto avec ce que les listes en montrent : ses visites et la moyenne des notes des membres. */
data class RestaurantSummary(
    @Embedded val restaurant: RestaurantEntity,
    val visitCount: Int,
    /** Moyenne sur 10 des notes données aux visites, tous membres confondus ; `null` sans note. */
    override val averageScore: Double?,
    /** La dernière visite, à la fin de son année si on n'a que l'année ; une visite sans date (`VisitDate.UNKNOWN`) ne compte pas. */
    val lastVisitEpochDay: Long?,
    /** La dernière photo de sa devanture ou de sa salle (AJI-160). */
    val coverSha256: String? = null,
) : ListedRestaurant {
    override val id: String get() = restaurant.id
    override val name: String get() = restaurant.name
    override val cuisine: String get() = restaurant.cuisine
    override val district: String get() = restaurant.district
    override val priceLevel: Int? get() = restaurant.priceLevel
    override val tags: List<String> get() = restaurant.tags
    override val recommendedBy: String get() = restaurant.recommendedBy
    override val createdAt: Long get() = restaurant.createdAt
}

@Dao
interface RestaurantDao {
    /**
     * Toutes les fiches avec leurs chiffres. Des agrégats joints une fois chacun (AJI-94) plutôt que trois sous-requêtes
     * par resto. La fiche entière reste lue : la recherche porte aussi sur la note et les tags.
     */
    @Query(
        """
        SELECT r.*, COALESCE(v.visitCount, 0) AS visitCount, s.averageScore, v.lastVisitEpochDay, c.coverSha256
        FROM restaurant r
        LEFT JOIN (
            SELECT restaurantId, COUNT(*) AS visitCount, MAX($VISIT_LATEST_DAY) AS lastVisitEpochDay
            FROM visit WHERE deletedAt IS NULL GROUP BY restaurantId
        ) v ON v.restaurantId = r.id
        LEFT JOIN (
            SELECT vi.restaurantId, AVG(rt.score) AS averageScore
            FROM rating rt JOIN visit vi ON rt.targetId = vi.id
            WHERE vi.deletedAt IS NULL AND rt.deletedAt IS NULL AND rt.targetType = 'visit' AND rt.score BETWEEN 1 AND 10
            GROUP BY vi.restaurantId
        ) s ON s.restaurantId = r.id
        LEFT JOIN (
            SELECT restaurantId, sha256 AS coverSha256, MAX(createdAt) FROM photo
            WHERE deletedAt IS NULL AND restaurantId <> '' AND kind = 'place' GROUP BY restaurantId
        ) c ON c.restaurantId = r.id
        WHERE r.deletedAt IS NULL
        ORDER BY r.createdAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<RestaurantSummary>>

    @Query("SELECT * FROM restaurant WHERE id = :id AND deletedAt IS NULL")
    fun observe(id: String): Flow<RestaurantEntity?>

    @Query("SELECT * FROM restaurant WHERE id = :id AND deletedAt IS NULL")
    suspend fun get(id: String): RestaurantEntity?

    /** Plats, commentaires et avis des visites actives, pour la recherche ; les plus récents d'abord. */
    @Query(
        """
        SELECT v.restaurantId, d.name AS dish, d.comment AS dishComment, '' AS visitComment, v.dateEpochDay, '' AS opinion
            FROM dish d JOIN visit v ON d.visitId = v.id
            WHERE d.deletedAt IS NULL AND v.deletedAt IS NULL
        UNION ALL
        SELECT restaurantId, '', '', comment, dateEpochDay, '' FROM visit WHERE deletedAt IS NULL AND comment <> ''
        UNION ALL
        SELECT v.restaurantId, '', '', '', v.dateEpochDay, o.text FROM visit_opinion o JOIN visit v ON o.visitId = v.id
            WHERE o.deletedAt IS NULL AND v.deletedAt IS NULL AND o.text <> ''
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

    /** Les fiches supprimées : leur lien, et celle qui les remplace si elles ont été fusionnées. Pour l'import Takeout. */
    @Query(
        """
        SELECT r.id AS id, r.sourceUrl AS url, m.secondId AS mergedInto
        FROM restaurant r LEFT JOIN restaurant_verdict m ON m.firstId = r.id AND m.same = 1 AND m.deletedAt IS NULL
        WHERE r.deletedAt IS NOT NULL
        """,
    )
    suspend fun deletedLinks(): List<DeletedLinkRow>

    /** Tous les restos du carnet, testés ou non, pour les statistiques. */
    @Query("SELECT id, name, cuisine FROM restaurant WHERE deletedAt IS NULL")
    fun observeForStats(): Flow<List<StatRestaurantRow>>

    /** De quoi en choisir un par son nom, sans lire les fiches ni leurs chiffres. */
    @Query("SELECT id, name FROM restaurant WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    suspend fun names(): List<RestaurantName>
}

data class RestaurantName(val id: String, val name: String)

data class DeletedLinkRow(val id: String, val url: String, val mergedInto: String?)

/** Un plat et son commentaire, le commentaire d'une visite, ou l'avis d'un membre. */
data class SearchTextRow(
    val restaurantId: String,
    val dish: String,
    val dishComment: String,
    val visitComment: String,
    val dateEpochDay: Long,
    val opinion: String = "",
)

data class StatRestaurantRow(val id: String, val name: String, val cuisine: String)
