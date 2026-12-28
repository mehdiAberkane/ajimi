package app.ajimi.data.sync

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.journal.RoomJournalPersistence
import app.ajimi.data.local.CuisineEntity
import app.ajimi.domain.cuisine.CuisineRow
import app.ajimi.domain.cuisine.Cuisines
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.InMemoryJournalPersistence
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.JournalWriter
import app.ajimi.domain.journal.UuidV7
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.PullResult
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.folder.DirectoryFileStore
import app.ajimi.sync.folder.FolderSyncBackend
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SyncEngineTest {

    private val notebook = "0190f1a2-0000-7000-8000-000000000001"

    /** Un téléphone simulé : son carnet, son horloge, son moteur de synchro. */
    private class Phone(member: String, notebook: String, backend: SyncBackend, pageSize: Int = SyncEngine.PAGE_SIZE, wall: () -> Long) {
        val store = InMemoryJournalPersistence()
        val clock = HlcClock(member, wall)
        private val applier = JournalApplier(store, notebook)
        val writer = JournalWriter(applier, clock, notebook, member)
        var cursor: SyncCursor? = null
            private set
        val engine = SyncEngine(
            backend,
            applier,
            clock,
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
            pageSize,
        )

        fun restaurant(id: String) = store.states[EntityType.RESTAURANT to id]
    }

    private fun backends(): List<() -> SyncBackend> {
        val memory = InMemorySyncBackend()
        val dir = Files.createTempDirectory("ajimi-engine").toFile()
        return listOf({ memory }, { FolderSyncBackend(DirectoryFileStore(dir), notebook) })
    }

    /** Laisse passer [pages] lectures, puis coupe le réseau. */
    private class Flaky(private val inner: SyncBackend, var pages: Int) : SyncBackend by inner {
        override suspend fun pull(since: SyncCursor?, max: Int): PullResult {
            if (pages-- <= 0) throw java.io.IOException("coupure")
            return inner.pull(since, max)
        }
    }

    @Test
    fun `an interrupted pull resumes where it stopped, without applying anything twice`() = runTest {
        backends().forEach { backend ->
            val a = Phone("member-a", notebook, backend()) { 1_000L }
            // Cinq envois : le dossier range chaque envoi dans un seul fichier, qu'une page ne coupe pas.
            repeat(5) { round ->
                repeat(5) { a.writer.write(EntityType.RESTAURANT, "r$round-$it", buildJsonObject { put("name", "Resto $round-$it") }) }
                a.engine.run()
            }

            val flaky = Flaky(backend(), pages = 1)
            val b = Phone("member-b", notebook, flaky, pageSize = 10) { 1_000L }
            assertTrue(runCatching { b.engine.run() }.exceptionOrNull() is java.io.IOException)
            val kept = b.store.entries.size
            assertTrue(kept in 10 until 25, "la première page est gardée : $kept")

            flaky.pages = Int.MAX_VALUE
            val report = b.engine.run()
            assertEquals(25 - kept, report.applied, "seules les entrées pas encore reçues sont appliquées")
            assertEquals(25, b.store.entries.size)
            assertTrue(b.store.transactions < 25, "par lots, pas une transaction par entrée")
        }
    }

    /** AJI-116 : les autres peuvent effacer ce que ce téléphone dit avoir lu. */
    @Test
    fun `the transport is told what was read once it is applied and saved, and only at the end`() = runTest {
        val shared = InMemorySyncBackend()
        val a = Phone("member-a", notebook, shared) { 1_000L }
        repeat(25) { i -> a.writer.write(EntityType.RESTAURANT, "r$i", buildJsonObject { put("name", "Resto $i") }) }
        a.engine.run()

        lateinit var b: Phone
        val told = mutableListOf<Triple<SyncCursor, SyncCursor?, Int>>()
        val paged = object : SyncBackend by shared {
            override suspend fun pull(since: SyncCursor?, max: Int): PullResult {
                val from = since?.value?.toInt() ?: 0
                val all = shared.pull(null).envelopes
                return PullResult(all.drop(from).take(10), SyncCursor("${minOf(from + 10, all.size)}"), more = from + 10 < all.size)
            }

            override suspend fun saved(cursor: SyncCursor): SyncCursor {
                told += Triple(cursor, b.cursor, b.store.entries.size)
                return SyncCursor(cursor.value + " dit")
            }
        }
        val flaky = Flaky(paged, pages = 2)
        b = Phone("member-b", notebook, flaky) { 1_000L }
        assertTrue(runCatching { b.engine.run() }.isFailure)
        assertEquals(emptyList(), told, "coupée avant la fin : rien n'est dit")

        flaky.pages = Int.MAX_VALUE
        b.engine.run()
        assertEquals(listOf(Triple(SyncCursor("25"), SyncCursor("25") as SyncCursor?, 25)), told)
        assertEquals(SyncCursor("25 dit"), b.cursor, "ce que rend le transport est enregistré")
    }

    @Test
    fun `the report lists what was received from the others, and tells the first pull apart`() = runTest {
        backends().forEach { backend ->
            val a = Phone("member-a", notebook, backend()) { 1_000L }
            val b = Phone("member-b", notebook, backend()) { 1_000L }
            a.writer.write(
                EntityType.RESTAURANT,
                "r1",
                buildJsonObject {
                    put("name", "Chez Lu")
                    put("createdAt", 1)
                },
            )
            a.engine.run()

            val first = b.engine.run()
            assertEquals(true, first.firstPull)
            assertEquals(listOf("r1"), first.changes.map { it.entityId })

            a.writer.write(
                EntityType.RESTAURANT,
                "r2",
                buildJsonObject {
                    put("name", "Takara")
                    put("createdAt", 2)
                },
            )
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

            a.writer.write(
                EntityType.RESTAURANT,
                "r1",
                buildJsonObject {
                    put("name", "Chez Lu")
                    put("cuisine", "Thaï")
                },
            )
            a.engine.run()
            b.engine.run()

            // Les deux modifient le même resto sans s'être synchronisés.
            wall = 2_000
            a.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Lulu") })
            wall = 2_500
            b.writer.write(
                EntityType.RESTAURANT,
                "r1",
                buildJsonObject {
                    put("cuisine", "Laotien")
                    put("name", "Chez Lulu")
                },
            )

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
            a.writer.write(
                EntityType.RESTAURANT,
                "r1",
                buildJsonObject {
                    put("name", "Chez Lu")
                    put("deletedAt", JsonNull)
                },
            )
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
    fun `a cuisine added on both phones before a sync is there once, on both`() = runTest {
        backends().forEach { backend ->
            val a = Phone("member-a", notebook, backend()) { 1_000L }
            val b = Phone("member-b", notebook, backend()) { 2_000L }

            suspend fun Phone.add(name: String) = Cuisines.add(emptyList(), name).added.forEach { row ->
                val entity = CuisineEntity(row.id, row.name, createdAt = 1)
                val fields = NotebookSession.changedFields(null, entity, CuisineEntity.serializer())
                writer.write(EntityType.CUISINE, row.id, JsonObject(fields))
            }

            fun Phone.list() = Cuisines.list(
                store.states.filterKeys { it.first == EntityType.CUISINE }.values.map {
                    val row = RoomJournalPersistence.JSON.decodeFromJsonElement(CuisineEntity.serializer(), it)
                    CuisineRow(row.id, row.name, row.deletedAt != null)
                },
                emptyList(),
            ).map { it.name }

            a.add("Péruvien")
            a.add("Laotien")
            b.add("peruvien")
            repeat(2) {
                a.engine.run()
                b.engine.run()
            }

            assertEquals(a.list(), b.list())
            assertEquals((Cuisines.DEFAULTS + "Laotien" + "peruvien").toSet(), a.list().toSet())
            assertEquals(Cuisines.DEFAULTS.size + 2, a.list().size)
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
                        id = "0190f1a2-0000-7000-8000-0000000000aa",
                        notebookId = "autre",
                        authorId = "member-b",
                        hlc = "000000000001000-00000-member-b",
                        schemaVersion = 1,
                        entityType = "person",
                        entityId = "p1",
                        fields = buildJsonObject { put("name", "X") },
                    ),
                ),
            ),
        )
        val report = Phone("member-a", notebook, shared) { 1_000L }.engine.run()
        assertEquals(2, report.rejected)
    }

    /** Une entrée déposée telle quelle dans le dossier ou sur le serveur, sans passer par un téléphone. */
    private fun forged(hlc: Hlc, fields: kotlinx.serialization.json.JsonObject) = EnvelopeCodec.encode(
        JournalEntry(
            id = UuidV7.generate(),
            notebookId = notebook,
            authorId = hlc.node,
            hlc = hlc.encode(),
            schemaVersion = JournalEntry.SCHEMA_VERSION,
            entityType = EntityType.RESTAURANT.wire,
            entityId = "forged-" + hlc.counter,
            fields = fields,
        ),
    )

    @Test
    fun `a forged entry with a full clock counter neither blocks the sync nor local writes`() = runTest {
        val backend = InMemorySyncBackend()
        var wall = 1_000_000L
        val a = Phone("member-a", notebook, backend) { wall }
        // Scénario A : compteur au maximum, heure un peu en avance.
        // Scénario B : compteur au maximum moins un, heure en avance de 23 h.
        backend.push(
            listOf(
                forged(Hlc(wall + 5_000, Hlc.MAX_COUNTER, "member-b"), buildJsonObject { put("name", "A") }),
                forged(Hlc(wall + 23 * 3_600_000L, Hlc.MAX_COUNTER - 1, "member-b"), buildJsonObject { put("name", "B") }),
            ),
        )
        val report = a.engine.run()
        assertEquals(2, report.received)

        // La synchro est allée au bout : la suivante ne relit rien, et une écriture locale passe.
        assertEquals(0, a.engine.run().received)
        val entry = a.writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Chez Lu") })
        assertTrue(Hlc.parse(entry.hlc)!! > Hlc(wall + 23 * 3_600_000L, Hlc.MAX_COUNTER - 1, "member-b"))
        wall += 1
        a.writer.write(EntityType.RESTAURANT, "r2", buildJsonObject { put("name", "Takara") })
    }

    @Test
    fun `an entry that makes the applier throw is rejected and the sync goes on`() = runTest {
        val backend = InMemorySyncBackend()
        val store = InMemoryJournalPersistence()
        val throwing = object : app.ajimi.domain.journal.JournalPersistence by store {
            override suspend fun saveState(type: EntityType, id: String, state: kotlinx.serialization.json.JsonObject): Boolean {
                if (id == "boom") throw IllegalStateException("valeur imprévue")
                return store.saveState(type, id, state)
            }
        }
        val clock = HlcClock("member-a", { 1_000L })
        var saved: SyncCursor? = null
        val engine = SyncEngine(
            backend,
            JournalApplier(throwing, notebook),
            clock,
            object : SyncOutbox {
                override suspend fun pending(limit: Int) = emptyList<JournalEntry>()
                override suspend fun markPushed(ids: List<String>) = Unit
            },
            object : SyncCursorStore {
                override suspend fun load() = saved
                override suspend fun save(cursor: SyncCursor) {
                    saved = cursor
                }
            },
        )
        val boom = EnvelopeCodec.encode(
            JournalEntry(
                id = UuidV7.generate(),
                notebookId = notebook,
                authorId = "member-b",
                hlc = Hlc(5_000, 0, "member-b").encode(),
                schemaVersion = JournalEntry.SCHEMA_VERSION,
                entityType = EntityType.RESTAURANT.wire,
                entityId = "boom",
                fields = buildJsonObject { put("name", "X") },
            ),
        )
        backend.push(listOf(boom, forged(Hlc(6_000, 0, "member-b"), buildJsonObject { put("name", "Ok") })))

        val report = engine.run()
        assertEquals(1, report.rejected)
        assertEquals(1, report.applied)
        // L'horloge n'a pas avancé jusqu'à l'entrée refusée seule : elle suit l'entrée acceptée.
        assertEquals(6_000L, clock.last().wallMillis)
        assertEquals(0, engine.run().received)
    }

    @Test
    fun `entries the transport refuses are kept and do not hold back the next ones`() = runTest {
        val shared = InMemorySyncBackend()
        var refusing = true
        // Un transport qui refuse les restos impairs, comme Firebase une entrée datée trop loin dans le futur.
        val picky = object : SyncBackend by shared {
            override suspend fun push(envelopes: List<SyncEnvelope>): Set<String> {
                val refused = envelopes.filter { refusing && "odd" in it.body }
                shared.push(envelopes - refused.toSet())
                return refused.map { it.id }.toSet()
            }
        }
        val a = Phone("member-a", notebook, picky) { 1_000L }
        val count = SyncEngine.BATCH_SIZE * 2 + 10
        repeat(count) {
            a.writer.write(
                EntityType.RESTAURANT,
                (
                    if (it % 2 ==
                        1
                    ) {
                        "odd"
                    } else {
                        "even"
                    }
                    ) + it,
                buildJsonObject { put("name", "R$it") },
            )
        }

        val first = a.engine.run()
        assertEquals(count / 2, first.pushed)
        assertEquals(count / 2, first.held)
        refusing = false
        val second = a.engine.run()
        assertEquals(count / 2 to 0, second.pushed to second.held)
        assertEquals(count, shared.pull(null).envelopes.size)
    }

    @Test
    fun `what the transport discarded counts as rejected`() = runTest {
        val damaged = object : SyncBackend by InMemorySyncBackend() {
            override suspend fun pull(since: SyncCursor?, max: Int) = PullResult(emptyList(), SyncCursor("1"), rejected = 2, newer = 3)
        }
        val report = Phone("member-a", notebook, damaged) { 1_000L }.engine.run()
        assertEquals(2 to 2, report.received to report.rejected)
        // Mises de côté jusqu'à une mise à jour : pas illisibles, et signalées à part (AJI-84).
        assertEquals(3, report.newer)
    }
}
