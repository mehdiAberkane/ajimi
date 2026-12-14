package app.ajimi.data.journal

import app.ajimi.data.local.OutingEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.JournalMerge
import app.ajimi.domain.journal.UuidV7
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Le format JSON des entités Room est celui du journal : il doit faire l'aller-retour sans perte. */
class EntityJsonTest {

    private val json = RoomJournalPersistence.JSON

    @Test
    fun `an entity survives the trip through the journal`() {
        val resto = RestaurantEntity(
            id = "r1",
            name = "Chez Lu",
            cuisine = "Thaï",
            priceLevel = 2,
            tags = listOf("terrasse"),
            latitude = 48.85,
            longitude = 2.35,
            createdAt = 1_000,
        )
        val fields = json.encodeToJsonElement(RestaurantEntity.serializer(), resto).jsonObject - JournalEntry.FIELD_ID
        val entry = JournalEntry(
            id = UuidV7.generate(),
            notebookId = "nb",
            authorId = "a",
            hlc = Hlc(1, 0, "a").encode(),
            schemaVersion = 1,
            entityType = EntityType.RESTAURANT.wire,
            entityId = "r1",
            fields = JsonObject(fields),
        )
        val merged = JournalMerge.merge(null, emptyMap(), entry).state
        assertEquals(resto, json.decodeFromJsonElement(RestaurantEntity.serializer(), merged))
    }

    @Test
    fun `an outing survives the trip through the journal`() {
        val outing = OutingEntity(
            id = "o1",
            restaurantId = "r1",
            dateEpochDay = 20_800,
            minuteOfDay = 19 * 60 + 30,
            note = "Réserver",
            reminderMinutes = 180,
            createdAt = 1_000,
        )
        val fields = json.encodeToJsonElement(OutingEntity.serializer(), outing).jsonObject - JournalEntry.FIELD_ID
        val entry = JournalEntry(
            id = UuidV7.generate(),
            notebookId = "nb",
            authorId = "a",
            hlc = Hlc(1, 0, "a").encode(),
            schemaVersion = 1,
            entityType = EntityType.OUTING.wire,
            entityId = "o1",
            fields = JsonObject(fields),
        )
        val merged = JournalMerge.merge(null, emptyMap(), entry).state
        assertEquals(outing, json.decodeFromJsonElement(OutingEntity.serializer(), merged))
    }

    @Test
    fun `a partial state takes default values`() {
        val state = buildJsonObject {
            put("id", "r1")
            put("name", "Chez Lu")
            putJsonArray("tags") {}
        }
        assertEquals(RestaurantEntity(id = "r1", name = "Chez Lu"), json.decodeFromJsonElement(RestaurantEntity.serializer(), state))
    }

    @Test
    fun `unknown fields from a newer version are ignored`() {
        val state = buildJsonObject {
            put("id", "x")
            put("score", 8)
            put("emoji", "🍜")
        }
        assertEquals(8, json.decodeFromJsonElement(RatingEntity.serializer(), state).score)
    }

    @Test
    fun `a field of the wrong type is refused`() {
        val state = buildJsonObject {
            put("id", "r1")
            put("priceLevel", "cher")
        }
        assertFailsWith<SerializationException> { json.decodeFromJsonElement(RestaurantEntity.serializer(), state) }
    }
}
