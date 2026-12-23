package app.ajimi.data.sync

import app.ajimi.data.NoTransports
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.SyncEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le ménage du journal (AJI-110) : ce qui reste suffit à refaire le même carnet, ici comme sur un nouveau téléphone. */
@RunWith(RobolectricTestRunner::class)
class JournalCompactionTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val folder = InMemorySyncBackend()
    private var compactions = 0
    private var kept: List<SyncEnvelope> = emptyList()
    private var refusedIds: Set<String> = emptySet()

    @AfterTest
    fun close() = phone.close()

    private val owner = object : NoTransports() {
        override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(
            folder,
            ownEntriesOnly = false,
            members = null,
            compaction = Compaction { refused, entries ->
                compactions++
                refusedIds = refused
                kept = entries()
            },
        )
    }

    private suspend fun journalSize() = phone.db.journalDao().stillCounting().size to count(phone, "SELECT COUNT(*) FROM journal")

    private suspend fun count(on: TestNotebook, sql: String, vararg args: String) = withContext(Dispatchers.IO) {
        on.db.query(sql, args).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }
    }

    @Test
    fun `what the owner refused is told to the compaction, and too much of it stops it`() = runTest {
        phone.start()
        val author = UuidV7.generate()
        fun envelope(body: String) = SyncEnvelope(
            UuidV7.generate(),
            phone.notebookId,
            author,
            Hlc(System.currentTimeMillis(), 0, author).encode(),
            1,
            body,
        )
        // Une valeur que cette version refuse, et un contenu qu'elle ne sait pas décoder.
        val outOfBounds = envelope("""{"entityType":"restaurant","entityId":"r1","fields":{"priceLevel":99}}""")
        val unreadable = envelope("autre chose")
        val good = envelope("""{"entityType":"restaurant","entityId":"r1","fields":{"name":"Chez Lu"}}""")
        folder.push(listOf(outOfBounds, unreadable, good))
        assertTrue(phone.syncRunner(owner).run())
        assertEquals(setOf(outOfBounds.id, unreadable.id), refusedIds)
        assertEquals(1, compactions)

        phone.meta.set(MetaKey.SYNC_COMPACTION_CHECK, null)
        folder.push(List(MAX_REFUSED) { envelope("autre chose") })
        assertTrue(phone.syncRunner(owner).run())
        assertEquals(1, compactions, "trop de refus : rien n'est effacé en ligne")
    }

    @Test
    fun `replaced entries are forgotten, and what remains rebuilds the same notebook elsewhere`() = runTest {
        phone.start()
        val restos = RestaurantRepository(phone.db.restaurantDao(), phone.session)
        fun fields(name: String, note: String = "") = RestaurantFields(name, "", "", "", null, emptyList(), "", note)
        val renamed = restos.save(null, fields("Premier nom"), now = 1_000)
        repeat(20) { restos.save(renamed, fields("Nom $it", note = "note $it"), now = 2_000L + it) }
        val untouched = restos.save(null, fields("Jamais changé"), now = 3_000)
        val gone = restos.save(null, fields("Fermé"), now = 4_000)
        restos.delete(gone, now = 5_000)
        val (_, before) = journalSize()

        assertTrue(phone.syncRunner(owner).run())
        val (counting, after) = journalSize()
        assertEquals(counting, after, "il ne reste que ce qui compte")
        assertTrue(after < before - 15, "$before entrées, puis $after")
        assertEquals(1, compactions)
        assertEquals(after, kept.size, "l'instantané est fait de ce qui reste")
        assertEquals("Nom 19", restos.get(renamed)?.name)

        // Pas plus d'une fois par jour, et le carnet vit sa vie ensuite.
        restos.save(renamed, fields("Nom final"))
        assertTrue(phone.syncRunner(owner).run())
        assertEquals(1, compactions)

        // Un nouveau téléphone qui ne reçoit que l'instantané a le même carnet qu'avant le dernier nom.
        val snapshotOnly = InMemorySyncBackend().apply { push(kept) }
        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            val fresh = object : NoTransports() {
                override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(snapshotOnly, false, null)
            }
            assertTrue(other.syncRunner(fresh).run())
            val there = RestaurantRepository(other.db.restaurantDao(), other.session)
            assertEquals("Nom 19", there.get(renamed)?.name)
            assertEquals("note 19", there.get(renamed)?.note)
            assertEquals("Jamais changé", there.get(untouched)?.name)
            assertNull(there.get(gone))
            val deleted = count(other, "SELECT COUNT(*) FROM restaurant WHERE id = ? AND deletedAt IS NOT NULL", gone)
            assertEquals(1, deleted, "une suppression reste une suppression")
        }
    }
}
