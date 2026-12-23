package app.ajimi.data.journal

import app.ajimi.data.NoTransports
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.restaurant.PlaceStatus
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Un champ ajouté par une version plus récente se retrouve après la mise à jour de ce téléphone (AJI-112). */
@RunWith(RobolectricTestRunner::class)
class NewerFieldTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val author = UuidV7.generate()
    private val start = System.currentTimeMillis()

    @AfterTest
    fun close() = phone.close()

    /** L'app d'avant l'état du lieu. */
    private val old = JournalApplier(
        phone.persistence,
        phone.notebookId,
        knownField = { type, field -> field != "placeStatus" && FieldBounds.knows(type, field) },
    )

    private fun entry(at: Long, fields: JsonObject) = JournalEntry(
        UuidV7.generate(),
        phone.notebookId,
        author,
        Hlc(start + at, 0, author).encode(),
        JournalEntry.SCHEMA_VERSION,
        EntityType.RESTAURANT.wire,
        "r1",
        fields,
    )

    private suspend fun resto() = phone.db.entityDao().restaurant("r1")!!

    @Test
    fun `every field of every entity has its bounds, or its entries would wait for an update forever`() {
        for (type in EntityType.entries) {
            assertEquals(emptyList(), phone.persistence.fieldsOf(type).filterNot { FieldBounds.knows(type, it) }, type.wire)
        }
    }

    @Test
    fun `the old version applies what it knows, and the updated one finds the rest`() = runTest {
        phone.start()
        val first = entry(
            1,
            buildJsonObject {
                put("name", "Chez Lu")
                put("placeStatus", PlaceStatus.CLOSED.wire)
            },
        )
        assertEquals(ApplyOutcome.APPLIED, old.apply(first, fromRemote = true))
        assertEquals(ApplyOutcome.DEFERRED, old.apply(entry(2, buildJsonObject { put("placeStatus", "") }), fromRemote = true))
        assertEquals(ApplyOutcome.APPLIED, old.apply(entry(3, buildJsonObject { put("name", "Lulu") }), fromRemote = true))
        assertEquals(ApplyOutcome.DEFERRED, old.replay(first))
        assertEquals("Lulu" to PlaceStatus.OPEN, resto().let { it.name to it.status })
        assertEquals(
            ApplyOutcome.APPLIED,
            old.apply(
                entry(
                    4,
                    buildJsonObject {
                        put("note", "Fini")
                        put("placeStatus", PlaceStatus.CLOSED.wire)
                    },
                ),
                fromRemote = true,
            ),
        )

        phone.syncRunner(NoTransports()).run()

        assertEquals("Lulu" to PlaceStatus.CLOSED, resto().let { it.name to it.status })
        assertTrue(phone.db.journalDao().deferred().isEmpty())
    }

    @Test
    fun `entries kept for later are read again only after an update, or when their day comes`() = runTest {
        phone.start()
        val runner = phone.syncRunner(NoTransports()).apply { appBuild = "1" }
        runner.run()
        val kept = entry(1, buildJsonObject { put("name", "Chez Lu") })
        phone.persistence.recordEntry(kept, pushed = true, applied = false)
        runner.run()
        assertEquals(listOf(kept.id), phone.db.journalDao().deferred(), "pas relue sans mise à jour")
        runner.appBuild = "2"
        runner.run()
        assertEquals("Chez Lu", resto().name)

        // Datée juste au-delà de la limite d'un jour : son heure vient pendant que l'app tourne.
        val tomorrow = entry(JournalApplier.MAX_AHEAD_MILLIS + 700, buildJsonObject { put("name", "Demain") })
        phone.persistence.recordEntry(tomorrow, pushed = true, applied = false)
        phone.meta.set(MetaKey.DEFERRED_REPLAYED_UNTIL, HlcClock.ceiling(start))
        while (System.currentTimeMillis() <= start + 700) Thread.sleep(20)
        runner.run()
        assertEquals("Demain", resto().name)
    }

    @Test
    fun `a field already lost by a version before the fix comes back once`() = runTest {
        phone.start()
        // Avant : l'entrée notée appliquée, l'heure du champ gardée, la valeur jetée.
        val lost = entry(
            1,
            buildJsonObject {
                put("name", "Chez Lu")
                put("placeStatus", PlaceStatus.CLOSED.wire)
            },
        )
        old.apply(lost, fromRemote = true)
        phone.persistence.markApplied(lost.id)
        phone.persistence.saveClocks(EntityType.RESTAURANT, "r1", mapOf("name" to lost.hlc, "placeStatus" to lost.hlc))
        old.apply(entry(2, buildJsonObject { put("name", "Lulu") }), fromRemote = true)

        phone.syncRunner(NoTransports()).run()

        assertEquals("Lulu" to PlaceStatus.CLOSED, resto().let { it.name to it.status })
    }
}
