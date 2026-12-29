package app.ajimi.data.journal

import androidx.room.withTransaction
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.CuisineEntity
import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.DishWishEntity
import app.ajimi.data.local.FieldClockEntity
import app.ajimi.data.local.JournalEntryEntity
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.NotebookSettingsEntity
import app.ajimi.data.local.OutingEntity
import app.ajimi.data.local.PersonEntity
import app.ajimi.data.local.PhotoEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantVerdictEntity
import app.ajimi.data.local.ThemeListEntity
import app.ajimi.data.local.ThemeListItemEntity
import app.ajimi.data.local.TonightVoteEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.local.VisitOpinionEntity
import app.ajimi.data.local.VisitPersonEntity
import app.ajimi.domain.journal.DeferredSize
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.JournalPersistence
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import javax.inject.Inject
import javax.inject.Singleton

/** Le journal sur Room : l'état de chaque entité vit dans sa table typée, lisible par l'UI. */
@Singleton
class RoomJournalPersistence @Inject constructor(private val db: AjimiDatabase) : JournalPersistence {

    private val journal = db.journalDao()
    private val entities = db.entityDao()

    private class Adapter<T>(val serializer: KSerializer<T>, val load: suspend (String) -> T?, val save: suspend (T) -> Unit)

    private val adapters: Map<EntityType, Adapter<*>> = mapOf(
        EntityType.MEMBER to Adapter(MemberEntity.serializer(), entities::member, entities::upsert),
        EntityType.RESTAURANT to Adapter(RestaurantEntity.serializer(), entities::restaurant, entities::upsert),
        EntityType.VISIT to Adapter(VisitEntity.serializer(), entities::visit, entities::upsert),
        EntityType.DISH to Adapter(DishEntity.serializer(), entities::dish, entities::upsert),
        EntityType.RATING to Adapter(RatingEntity.serializer(), entities::rating, entities::upsert),
        EntityType.PERSON to Adapter(PersonEntity.serializer(), entities::person, entities::upsert),
        EntityType.VISIT_PERSON to Adapter(VisitPersonEntity.serializer(), entities::visitPerson, entities::upsert),
        EntityType.PHOTO to Adapter(PhotoEntity.serializer(), entities::photo, entities::upsert),
        EntityType.OUTING to Adapter(OutingEntity.serializer(), entities::outing, entities::upsert),
        EntityType.CUISINE to Adapter(CuisineEntity.serializer(), entities::cuisine, entities::upsert),
        EntityType.THEME_LIST to Adapter(ThemeListEntity.serializer(), entities::themeList, entities::upsert),
        EntityType.THEME_LIST_ITEM to Adapter(ThemeListItemEntity.serializer(), entities::themeListItem, entities::upsert),
        EntityType.TONIGHT_VOTE to Adapter(TonightVoteEntity.serializer(), entities::tonightVote, entities::upsert),
        EntityType.DISH_WISH to Adapter(DishWishEntity.serializer(), entities::dishWish, entities::upsert),
        EntityType.VISIT_OPINION to Adapter(VisitOpinionEntity.serializer(), entities::visitOpinion, entities::upsert),
        EntityType.NOTEBOOK_SETTINGS to Adapter(NotebookSettingsEntity.serializer(), entities::notebookSettings, entities::upsert),
        EntityType.RESTAURANT_VERDICT to
            Adapter(RestaurantVerdictEntity.serializer(), entities::restaurantVerdict, entities::upsert),
    )

    override suspend fun <R> transaction(block: suspend () -> R): R = db.withTransaction { block() }

    override suspend fun hasEntry(id: String): Boolean = journal.exists(id)

    override suspend fun loadState(type: EntityType, id: String): JsonObject? = adapter(type).loadJson(id)

    override suspend fun loadClocks(type: EntityType, id: String): Map<String, String> =
        journal.clocks(type.wire, id).associate { it.field to it.hlc }

    override suspend fun entriesAt(type: EntityType, id: String, hlc: String): List<JournalEntry> =
        journal.entriesAt(type.wire, id, hlc).map { it.toEntry() }

    override suspend fun saveState(type: EntityType, id: String, state: JsonObject): Boolean = adapter(type).saveJson(state)

    override suspend fun saveClocks(type: EntityType, id: String, clocks: Map<String, String>) {
        journal.upsertClocks(clocks.map { (field, hlc) -> FieldClockEntity(type.wire, id, field, hlc) })
    }

    override suspend fun recordEntry(entry: JournalEntry, pushed: Boolean, applied: Boolean) {
        journal.insert(
            JournalEntryEntity(
                id = entry.id,
                notebookId = entry.notebookId,
                authorId = entry.authorId,
                hlc = entry.hlc,
                schemaVersion = entry.schemaVersion,
                entityType = entry.entityType,
                entityId = entry.entityId,
                fields = JSON.encodeToString(JsonObject.serializer(), entry.fields),
                pushed = pushed,
                applied = applied,
            ),
        )
    }

    override suspend fun markApplied(id: String) = journal.markApplied(id)

    override suspend fun deferredBy(authorId: String): DeferredSize = journal.deferredBy(authorId)

    /** Les champs que l'entité de [type] sait garder, tels qu'ils s'écrivent dans le journal. */
    internal fun fieldsOf(type: EntityType): List<String> = adapter(type).serializer.descriptor.let { d ->
        (0 until d.elementsCount).map(d::getElementName)
    }

    private fun adapter(type: EntityType): Adapter<*> = adapters.getValue(type)

    private suspend fun <T> Adapter<T>.loadJson(id: String): JsonObject? =
        load(id)?.let { JSON.encodeToJsonElement(serializer, it).jsonObject }

    private suspend fun <T> Adapter<T>.saveJson(state: JsonObject): Boolean {
        val entity = try {
            JSON.decodeFromJsonElement(serializer, state)
        } catch (_: SerializationException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }
        save(entity)
        return true
    }

    companion object {
        /** L'entrée telle que l'envoie la synchro. */
        fun JournalEntryEntity.toEntry(): JournalEntry = JournalEntry(
            id = id,
            notebookId = notebookId,
            authorId = authorId,
            hlc = hlc,
            schemaVersion = schemaVersion,
            entityType = entityType,
            entityId = entityId,
            fields = JSON.decodeFromString(JsonObject.serializer(), fields),
        )

        /** Les champs inconnus (ajoutés par une version plus récente) sont ignorés, pas refusés. */
        val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = true
        }
    }
}
