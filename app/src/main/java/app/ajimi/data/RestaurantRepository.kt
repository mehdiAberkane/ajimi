package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.DeletedLinkRow
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantName
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.local.SearchTextRow
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.restaurant.RestaurantFields
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Les deux listes : un resto est « testé » dès sa première visite, et redevient « à tester » si on les supprime toutes. */
data class RestaurantLists(val toTry: List<RestaurantSummary> = emptyList(), val tried: List<RestaurantSummary> = emptyList()) {
    companion object {
        fun from(summaries: List<RestaurantSummary>): RestaurantLists {
            val (tried, toTry) = summaries.partition { it.visitCount > 0 }
            return RestaurantLists(
                toTry = toTry,
                tried = Ranking.byAverage(tried, { it.averageScore }, { it.restaurant.name }),
            )
        }
    }
}

internal fun RestaurantEntity.with(fields: RestaurantFields) = copy(
    name = fields.name,
    address = fields.address,
    district = fields.district,
    cuisine = fields.cuisine,
    priceLevel = fields.priceLevel,
    tags = fields.tags,
    recommendedBy = fields.recommendedBy,
    note = fields.note,
    sourceUrl = fields.sourceUrl,
    latitude = fields.latitude,
    longitude = fields.longitude,
    openingHours = fields.openingHours,
    placeStatus = fields.status.wire,
    phone = fields.phone,
    bookingUrl = fields.bookingUrl,
    closures = fields.closures,
    diets = fields.diets,
)

internal fun RestaurantEntity.fields() = RestaurantFields(
    name, address, district, cuisine, priceLevel, tags, recommendedBy, note,
    sourceUrl, latitude, longitude, openingHours, status, phone, bookingUrl, closures, diets,
)

@Singleton
class RestaurantRepository @Inject constructor(private val dao: RestaurantDao, private val session: NotebookSession) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Une seule lecture partagée par les écrans ouverts en même temps (listes, carte, « Ce soir ? »), triée hors du fil
     * principal (AJI-94). Sa première valeur peut dater d'avant une écriture toute récente : pour lire une seule fois, [lists].
     */
    private val shared: Flow<RestaurantLists> = dao.observeSummaries()
        .map(RestaurantLists::from)
        .flowOn(Dispatchers.Default)
        .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0, replayExpirationMillis = 0), replay = 1)

    fun observeLists(): Flow<RestaurantLists> = shared

    /** Les listes telles que la base les a maintenant, écritures toutes récentes comprises. */
    suspend fun lists(): RestaurantLists = dao.observeSummaries().first().let {
        withContext(Dispatchers.Default) { RestaurantLists.from(it) }
    }

    /** Plats et commentaires, pour la recherche. */
    fun observeSearchTexts(): Flow<List<SearchTextRow>> = dao.observeSearchTexts()

    fun observe(id: String): Flow<RestaurantEntity?> = dao.observe(id)

    suspend fun get(id: String): RestaurantEntity? = dao.get(id)

    suspend fun names(): List<RestaurantName> = dao.names()

    /** Les liens des fiches supprimées, fusions comprises. */
    suspend fun deletedLinks(): List<DeletedLinkRow> = dao.deletedLinks()

    /** Crée un resto ([id] nul, avec son [placeId] s'il est connu) ou modifie le sien. @return son id. @throws DeletedMeanwhileException s'il a été supprimé. */
    suspend fun save(id: String?, fields: RestaurantFields, now: Long = System.currentTimeMillis(), placeId: String = ""): String {
        val before = toEdit(id, id?.let { dao.get(it) })
        val base = before ?: RestaurantEntity(id = UuidV7.generate(now), createdAt = now, placeId = placeId)
        val after = base.with(fields)
        session.save(EntityType.RESTAURANT, after.id, before, after, RestaurantEntity.serializer())
        return after.id
    }

    /** Suppression douce : le resto disparaît de tous les téléphones, mais reste dans le journal. */
    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.RESTAURANT, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }
}
