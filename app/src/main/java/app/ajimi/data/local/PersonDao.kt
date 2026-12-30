package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Une personne et le nombre de visites faites avec elle. */
data class PersonSummary(val id: String, val name: String, val visitCount: Int, val diets: List<String> = emptyList())

/** Une personne présente à une visite. */
data class VisitPersonName(val visitId: String, val personId: String, val name: String)

/** Une personne avec qui on est allés dans un resto. */
data class RestaurantPerson(val restaurantId: String, val personId: String)

/** Une visite faite avec une personne, avec le resto. */
data class PersonVisit(
    val visitId: String,
    val restaurantId: String,
    val restaurantName: String,
    val dateEpochDay: Long,
    val visitYear: Int?,
)

/** Le nom d'une personne, sans ses chiffres. */
data class PersonNameRow(val id: String, val name: String)

@Dao
interface PersonDao {
    /** Les noms des personnes, sans compter leurs visites : pour retrouver une personne par son nom (AJI-95). */
    @Query("SELECT id, name FROM person WHERE deletedAt IS NULL")
    suspend fun activeNames(): List<PersonNameRow>

    @Query("SELECT id, name FROM person WHERE deletedAt IS NULL")
    fun observeNames(): Flow<List<PersonNameRow>>

    @Query(
        """
        SELECT p.id, p.name, p.diets,
            (SELECT COUNT(*) FROM visit_person vp JOIN visit v ON vp.visitId = v.id
                JOIN restaurant r ON v.restaurantId = r.id
                WHERE vp.personId = p.id AND vp.deletedAt IS NULL AND v.deletedAt IS NULL AND r.deletedAt IS NULL) AS visitCount
        FROM person p WHERE p.deletedAt IS NULL ORDER BY p.name COLLATE NOCASE
        """,
    )
    fun observeActive(): Flow<List<PersonSummary>>

    @Query("SELECT * FROM person WHERE id = :id AND deletedAt IS NULL")
    fun observe(id: String): Flow<PersonEntity?>

    /** Y compris une personne supprimée, pour pouvoir la rétablir. */
    @Query("SELECT * FROM person WHERE id = :id")
    suspend fun get(id: String): PersonEntity?

    @Query(
        """
        SELECT vp.visitId, p.id AS personId, p.name FROM visit_person vp
        JOIN person p ON vp.personId = p.id JOIN visit v ON vp.visitId = v.id
        WHERE v.restaurantId = :restaurantId AND vp.deletedAt IS NULL AND p.deletedAt IS NULL
        ORDER BY p.name COLLATE NOCASE
        """,
    )
    fun observeForRestaurant(restaurantId: String): Flow<List<VisitPersonName>>

    @Query("SELECT * FROM visit_person WHERE visitId = :visitId")
    suspend fun linksForVisit(visitId: String): List<VisitPersonEntity>

    @Query(
        """
        SELECT p.* FROM visit_person vp JOIN person p ON vp.personId = p.id
        WHERE vp.visitId = :visitId AND vp.deletedAt IS NULL AND p.deletedAt IS NULL
        ORDER BY p.name COLLATE NOCASE
        """,
    )
    suspend fun peopleForVisit(visitId: String): List<PersonEntity>

    @Query(
        """
        SELECT v.id AS visitId, r.id AS restaurantId, r.name AS restaurantName, v.dateEpochDay, v.visitYear
        FROM visit_person vp JOIN visit v ON vp.visitId = v.id JOIN restaurant r ON v.restaurantId = r.id
        WHERE vp.personId = :personId AND vp.deletedAt IS NULL AND v.deletedAt IS NULL AND r.deletedAt IS NULL
        ORDER BY $VISIT_SORT_DAY DESC
        """,
    )
    fun observeVisits(personId: String): Flow<List<PersonVisit>>

    /** Les restos où on est allés avec cette personne. */
    @Query(
        """
        SELECT DISTINCT v.restaurantId FROM visit_person vp JOIN visit v ON vp.visitId = v.id
        WHERE vp.personId = :personId AND vp.deletedAt IS NULL AND v.deletedAt IS NULL
        """,
    )
    fun observeRestaurantIds(personId: String): Flow<List<String>>

    @Query(
        """
        SELECT DISTINCT v.restaurantId, vp.personId FROM visit_person vp
        JOIN visit v ON vp.visitId = v.id JOIN person p ON vp.personId = p.id
        WHERE vp.deletedAt IS NULL AND v.deletedAt IS NULL AND p.deletedAt IS NULL
        """,
    )
    fun observeRestaurantPeople(): Flow<List<RestaurantPerson>>
}
