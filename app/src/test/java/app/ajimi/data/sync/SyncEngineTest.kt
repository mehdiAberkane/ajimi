package app.ajimi.data.sync

import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.InMemoryJournalPersistence
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.JournalWriter
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.folder.DirectoryFileStore
import app.ajimi.sync.folder.FolderSyncBackend
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncEngineTest {

    private val notebook = "0190f1a2-0000-7000-8000-000000000001"

    /** Un téléphone simulé : son carnet, son horloge, son moteur de synchro. */
    private class Phone(member: String, notebook: String, backend: SyncBackend, wall: () -> Long) {
        val store = InMemoryJournalPersistence()
        val clock = HlcClock(member, wall)
        private val applier = JournalApplier(store, notebook)
        val writer = JournalWriter(applier, clock, notebook, member)
        private var cursor: SyncCursor? = null
        val engine = SyncEngine(
            backend, applier, clock,
            object : SyncOutbox {
                override suspend fun pending(limit: Int) = store.pending().take(limit)
                override suspend fun markPushed(ids: List<String>) = store.markPushed(ids)
            },
            object : SyncCursorStore {
                override suspend fun load() = cursor
                override suspend fun save(cursor: SyncCursor) {
                    this@Phone.cursor = cursor
                }
            },
        )

        fun restaurant(id: String) = store.states[EntityType.RESTAURANT to id]
    }

    private fun backends(): List<() -> SyncBackend> {
        val memory = InMemorySyncBackend()
        val dir = Files.createTempDirectory("ajimi-engine").toFile()
        return listOf({ memory }, { FolderSyncBackend(DirectoryFileStore(dir), notebook) })
    }

    @Test
    fun `the report lists what was received from the others, and tells the first pull apart`() = runTest {
        backends().forEach { backend ->
            val a = Phone("member-a", notebook, backend()) { 1_000L }
            val b = Phone("member-b", notebook, backend()) { 1_000L }
            a.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Chez Lu"); put("createdAt", 1) })
            a.engine.run()

            val first = b.engine.run()
            assertEquals(true, first.firstPull)
            assertEquals(listOf("r1"), first.changes.map { it.entityId })

            a.writer.write(EntityType.RESTAURANT, "r2", buildJsonObject { put("name", "Takara"); put("createdAt", 2) })
            a.engine.run()
            val next = b.engine.run()
            assertEquals(false, next.firstPull)
            assertEquals(listOf("r2"), next.changes.map { it.entityId })
            // Ses propres entrées, relues dans le dossier, ne reviennent pas comme des changements.
            assertEquals(emptyList(), a.engine.run().changes)
        }
    }

    @Test
    fun `concurrent edits converge on both phones`() = runTest {
        backends().forEach { backend ->
            var wall = 1_000L
            val a = Phone("member-a", notebook, backend()) { wall }
            val b = Phone("member-b", notebook, backend()) { wall }

            a.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Chez Lu"); put("cuisine", "Thaï") })
            a.engine.run()
            b.engine.run()

            // Les deux modifient le même resto sans s'être synchronisés.
            wall = 2_000
            a.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Lulu") })
            wall = 2_500
            b.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("cuisine", "Laotien"); put("name", "Chez Lulu") })

            repeat(2) {
                a.engine.run()
                b.engine.run()
            }

            assertEquals(a.restaurant("r1"), b.restaurant("r1"))
            assertEquals(JsonPrimitive("Chez Lulu"), a.restaurant("r1")!!["name"])
            assertEquals(JsonPrimitive("Laotien"), a.restaurant("r1")!!["cuisine"])
        }
    }

    @Test
    fun `a deletion on one phone and an edit on the other both survive`() = runTest {
        backends().forEach { backend ->
            var wall = 1_000L
            val a = Phone("member-a", notebook, backend()) { wall }
            val b = Phone("member-b", notebook, backend()) { wall }
            a.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Chez Lu"); put("deletedAt", JsonNull) })
            a.engine.run()
            b.engine.run()

            wall = 2_000
            a.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("deletedAt", 2_000L) })
            b.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("note", "très bon") })
            repeat(2) {
                a.engine.run()
                b.engine.run()
            }

            assertEquals(a.restaurant("r1"), b.restaurant("r1"))
            assertEquals(JsonPrimitive(2_000L), b.restaurant("r1")!!["deletedAt"])
            assertEquals(JsonPrimitive("très bon"), a.restaurant("r1")!!["note"])
        }
    }

    @Test
    fun `running again does not resend nor reapply anything`() = runTest {
        val shared = InMemorySyncBackend()
        val a = Phone("member-a", notebook, shared) { 1_000L }
        a.writer.write(EntityType.PERSON, "p1", buildJsonObject { put("name", "Sarah") })
        assertEquals(1, a.engine.run().pushed)
        val second = a.engine.run()
        assertEquals(0, second.pushed)
        assertEquals(0, second.applied)
    }

    @Test
    fun `unreadable or foreign envelopes are counted as rejected`() = runTest {
        val shared = InMemorySyncBackend()
        shared.push(
            listOf(
                SyncEnvelope("x", notebook, "member-b", "000000000001000-00000-member-b", 1, "pas du json"),
                EnvelopeCodec.encode(
                    JournalEntry(
                        id = "0190f1a2-0000-7000-8000-0000000000aa", notebookId = "autre", authorId = "member-b",
                        hlc = "000000000001000-00000-member-b", schemaVersion = 1, entityType = "person",
                        entityId = "p1", fields = buildJsonObject { put("name", "X") },
                    ),
                ),
            ),
        )
        val report = Phone("member-a", notebook, shared) { 1_000L }.engine.run()
        assertEquals(2, report.rejected)
    }
}
