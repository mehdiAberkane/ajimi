package app.ajimi.data.journal

import android.database.sqlite.SQLiteConstraintException
import app.ajimi.data.TestNotebook
import app.ajimi.data.journal.RoomJournalPersistence.Companion.toEntry
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le journal sur une vraie base. */
@RunWith(RobolectricTestRunner::class)
class RoomJournalPersistenceTest {
    private val phone = TestNotebook(UuidV7.generate(), "member-a")
    private val persistence = phone.persistence
    private val journal = phone.db.journalDao()

    @AfterTest
    fun close() = phone.close()

    private fun entry(wall: Long, id: String = UuidV7.generate()) = JournalEntry(
        id = id,
        notebookId = phone.notebookId,
        authorId = "member-a",
        hlc = Hlc(wall, 0, "member-a").encode(),
        schemaVersion = JournalEntry.SCHEMA_VERSION,
        entityType = EntityType.RESTAURANT.wire,
        entityId = "r1",
        fields = buildJsonObject { put("name", "Chez Lu « l'été »\n🍜") },
    )

    @Test
    fun `every kind of entity is stored and read back`() = runTest {
        for (type in EntityType.entries) {
            assertNull(persistence.loadState(type, "x"), type.name)
            assertTrue(persistence.saveState(type, "x", buildJsonObject { put("id", "x") }), type.name)
            val state = persistence.loadState(type, "x")!!
            assertEquals(JsonPrimitive("x"), state["id"], type.name)
            val changed = JsonObject(state + ("deletedAt" to JsonPrimitive(42)))
            assertTrue(persistence.saveState(type, "x", changed), type.name)
            assertEquals(changed, persistence.loadState(type, "x"), type.name)
        }
    }

    @Test
    fun `a state of the wrong shape is refused, and leaves the old one`() = runTest {
        val type = EntityType.RESTAURANT
        assertTrue(
            persistence.saveState(
                type,
                "r1",
                buildJsonObject {
                    put("id", "r1")
                    put("name", "Chez Lu")
                },
            ),
        )
        assertFalse(
            persistence.saveState(
                type,
                "r1",
                buildJsonObject {
                    put("id", "r1")
                    put("latitude", "ici")
                },
            ),
        )
        assertEquals(JsonPrimitive("Chez Lu"), persistence.loadState(type, "r1")!!["name"])
        // Un champ ajouté par une version plus récente ne bloque pas l'entrée.
        assertTrue(
            persistence.saveState(
                type,
                "r1",
                buildJsonObject {
                    put("id", "r1")
                    put("futur", 1)
                },
            ),
        )
    }

    @Test
    fun `clocks are kept field by field`() = runTest {
        val type = EntityType.RESTAURANT
        persistence.saveClocks(type, "r1", mapOf("name" to "1", "note" to "1"))
        persistence.saveClocks(type, "r1", mapOf("name" to "2"))
        persistence.saveClocks(type, "r2", mapOf("name" to "9"))
        persistence.saveClocks(EntityType.VISIT, "r1", mapOf("name" to "8"))
        assertEquals(mapOf("name" to "2", "note" to "1"), persistence.loadClocks(type, "r1"))
    }

    @Test
    fun `entries wait for the sync in order, and come back identical`() = runTest {
        val (late, early, received) = listOf(entry(3_000), entry(1_000), entry(2_000))
        persistence.recordEntry(late, pushed = false, applied = true)
        persistence.recordEntry(early, pushed = false, applied = true)
        persistence.recordEntry(received, pushed = true, applied = false)
        assertTrue(persistence.hasEntry(late.id))
        assertFalse(persistence.hasEntry("autre"))
        assertEquals(listOf(early, late), journal.pending(10).map { it.toEntry() })
        assertEquals(listOf(received), journal.deferred().map { it.toEntry() })
        assertEquals(late.hlc, journal.maxHlc(HlcClock.ceiling(3_000)))
        persistence.recordEntry(entry(9_000), pushed = true, applied = false)
        assertEquals(late.hlc, journal.maxHlc(HlcClock.ceiling(9_000)), "pas une entrée mise de côté")
        assertEquals(null, journal.maxHlc(HlcClock.ceiling(-JournalApplier.MAX_AHEAD_MILLIS)), "ni au-delà de la limite")
        journal.markApplied(journal.deferred().last().id)

        journal.markPushed(listOf(early.id))
        persistence.markApplied(received.id)
        assertEquals(listOf(late), journal.pending(10).map { it.toEntry() })
        assertEquals(emptyList(), journal.deferred())
    }

    @Test
    fun `a transaction that fails leaves nothing behind`() = runTest {
        val entry = entry(1_000)
        persistence.recordEntry(entry, pushed = false, applied = true)
        assertFailsWith<SQLiteConstraintException> {
            persistence.transaction {
                persistence.saveState(EntityType.RESTAURANT, "r1", buildJsonObject { put("id", "r1") })
                persistence.recordEntry(entry, pushed = false, applied = true)
            }
        }
        assertNull(persistence.loadState(EntityType.RESTAURANT, "r1"))
        assertEquals(1, phone.db.backupDao().journalCount())
    }
}
