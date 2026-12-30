package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Pour ranger les visites, comme `VisitDate.sortDay` : le jour, sinon le début de l'année seule (AJI-175), sinon nul. */
internal const val VISIT_SORT_DAY =
    "CASE WHEN dateEpochDay <> 0 THEN dateEpochDay ELSE CAST(julianday(visitYear || '-01-01') - 2440587.5 AS INTEGER) END"

/** Le dernier jour où la visite a pu avoir lieu : la fin de l'année, pour une année seule. */
internal const val VISIT_LATEST_DAY =
    "CASE WHEN dateEpochDay <> 0 THEN dateEpochDay ELSE CAST(julianday(visitYear || '-12-31') - 2440587.5 AS INTEGER) END"

/** Une visite active d'un resto actif, pour les statistiques. */
data class StatVisitRow(
    val visitId: String,
    val restaurantId: String,
    val restaurantName: String,
    val cuisine: String,
    val dateEpochDay: Long,
    val pricePaidCents: Long?,
    val invitedBy: String,
    /** Combien à table, si on l'a dit. */
    val partySize: Int? = null,
    /** Combien de personnes « avec qui ». */
    val people: Int = 0,
    val visitYear: Int? = null,
)

/** Un plat d'une visite active d'un resto actif, pour « Notre année ». */
data class StatDishRow(val dishId: String, val name: String, val restaurantName: String, val dateEpochDay: Long, val visitYear: Int? = null)

/** La moyenne d'un critère pour un resto, tous membres et toutes visites confondus. */
data class CriterionAverageRow(val restaurantId: String, val targetType: String, val average: Double)

@Dao
interface VisitDao {
    @Query(
        """
        SELECT v.id AS visitId, v.restaurantId, r.name AS restaurantName, r.cuisine, v.dateEpochDay, v.visitYear, v.pricePaidCents,
            v.invitedBy, v.partySize,
            (SELECT COUNT(*) FROM visit_person vp JOIN person p ON p.id = vp.personId
                WHERE vp.visitId = v.id AND vp.deletedAt IS NULL AND p.deletedAt IS NULL) AS people
        FROM visit v JOIN restaurant r ON r.id = v.restaurantId
        WHERE v.deletedAt IS NULL AND r.deletedAt IS NULL
        """,
    )
    fun observeAllForStats(): Flow<List<StatVisitRow>>

    @Query(
        """
        SELECT d.id AS dishId, d.name, r.name AS restaurantName, v.dateEpochDay, v.visitYear
        FROM dish d JOIN visit v ON v.id = d.visitId JOIN restaurant r ON r.id = v.restaurantId
        WHERE d.deletedAt IS NULL AND v.deletedAt IS NULL AND r.deletedAt IS NULL AND d.name != ''
        """,
    )
    fun observeAllDishesForStats(): Flow<List<StatDishRow>>

    /** Toutes les notes actives de plats. */
    @Query("SELECT * FROM rating WHERE targetType = 'dish' AND deletedAt IS NULL AND score BETWEEN 1 AND 10")
    fun observeAllDishRatings(): Flow<List<RatingEntity>>

    /** Toutes les notes actives de visites (celles de visites supprimées sont écartées par la jointure de l'appelant). */
    @Query("SELECT * FROM rating WHERE targetType = 'visit' AND deletedAt IS NULL AND score BETWEEN 1 AND 10")
    fun observeAllVisitRatings(): Flow<List<RatingEntity>>

    @Query("SELECT * FROM visit WHERE restaurantId = :restaurantId AND deletedAt IS NULL ORDER BY $VISIT_SORT_DAY DESC, createdAt DESC")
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

    /** Les notes par critère (`visit-food`…) des visites actives d'un resto. */
    @Query(
        """
        SELECT rt.* FROM rating rt JOIN visit v ON rt.targetId = v.id
        WHERE v.restaurantId = :restaurantId AND v.deletedAt IS NULL
            AND rt.targetType LIKE 'visit-%' AND rt.deletedAt IS NULL
        """,
    )
    fun observeCriterionRatings(restaurantId: String): Flow<List<RatingEntity>>

    @Query(
        """
        SELECT v.restaurantId, rt.targetType, AVG(rt.score) AS average
        FROM rating rt JOIN visit v ON rt.targetId = v.id
        WHERE v.deletedAt IS NULL AND rt.deletedAt IS NULL
            AND rt.targetType LIKE 'visit-%' AND rt.score BETWEEN 1 AND 10
        GROUP BY v.restaurantId, rt.targetType
        """,
    )
    fun observeCriterionAverages(): Flow<List<CriterionAverageRow>>

    /** Les avis des visites actives d'un resto. */
    @Query(
        """
        SELECT o.* FROM visit_opinion o JOIN visit v ON o.visitId = v.id
        WHERE v.restaurantId = :restaurantId AND v.deletedAt IS NULL AND o.deletedAt IS NULL AND o.text <> ''
        """,
    )
    fun observeOpinions(restaurantId: String): Flow<List<VisitOpinionEntity>>

    /** Y compris un avis retiré, pour pouvoir le redonner. */
    @Query("SELECT * FROM visit_opinion WHERE id = :id")
    suspend fun opinion(id: String): VisitOpinionEntity?

    /** Le jour de la dernière visite datée d'un resto ; `null` s'il n'y en a pas. */
    @Query("SELECT MAX(NULLIF(dateEpochDay, 0)) FROM visit WHERE restaurantId = :restaurantId AND deletedAt IS NULL")
    suspend fun lastVisitDay(restaurantId: String): Long?

    /** Le taux de la dernière visite payée dans cette devise. */
    @Query(
        "SELECT perEuro FROM visit WHERE currency = :currency AND perEuro IS NOT NULL AND deletedAt IS NULL ORDER BY createdAt DESC LIMIT 1",
    )
    suspend fun lastRate(currency: String): Double?

    @Query("SELECT * FROM visit WHERE id = :id AND deletedAt IS NULL")
    suspend fun get(id: String): VisitEntity?

    /** Y compris une note retirée, pour pouvoir la redonner. */
    @Query("SELECT * FROM rating WHERE id = :id")
    suspend fun rating(id: String): RatingEntity?
}
