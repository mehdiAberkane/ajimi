package app.ajimi.sync.folder

import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderSyncBackendTest {

    private val notebook = "0190f1a2-0000-7000-8000-000000000001"
    private val dir: File = Files.createTempDirectory("ajimi-sync").toFile()
    private val phoneA = FolderSyncBackend(DirectoryFileStore(dir), notebook)
    private val phoneB = FolderSyncBackend(DirectoryFileStore(dir), notebook)

    private fun envelope(id: String, author: String, wall: Long) = SyncEnvelope(
        id = id,
        notebookId = notebook,
        authorId = author,
        hlc = "%015d-%05d-%s".format(wall, 0, author),
        schemaVersion = 1,
        body = """{"n":"$id"}""",
    )

    private fun authorDir(author: String) = File(dir, "ajimi/$notebook/journal/$author")

    @Test
    fun `each member writes in its own folder and reads both`() = runTest {
        phoneA.push(listOf(envelope("a1", "member-a", 1), envelope("a2", "member-a", 2)))
        phoneB.push(listOf(envelope("b1", "member-b", 3)))

        assertEquals(1, authorDir("member-a").list()!!.size)
        assertEquals(1, authorDir("member-b").list()!!.size)
        assertEquals(listOf("a1", "a2", "b1"), phoneB.pull(null).envelopes.map { it.id })
    }

    @Test
    fun `a pull cut into pages never splits a file and resumes with the next one`() = runTest {
        repeat(5) { file -> phoneA.push(List(3) { envelope("a$file-$it", "member-a", file * 10L + it) }) }
        phoneB.push(listOf(envelope("b1", "member-b", 100)))

        val pages = mutableListOf<List<String>>()
        var cursor: SyncCursor? = null
        do {
            val page = phoneB.pull(cursor, max = 4)
            pages += page.envelopes.map { it.id }
            cursor = page.cursor
        } while (page.more)

        assertEquals(listOf(6, 6, 4), pages.map { it.size })
        assertEquals(16, pages.flatten().toSet().size, "rien de perdu ni de rendu deux fois")
        assertEquals(emptyList(), phoneB.pull(cursor).envelopes)
    }

    @Test
    fun `the cursor skips files already read but not files that arrive late`() = runTest {
        phoneA.push(listOf(envelope("a2", "member-a", 20)))
        val first = phoneB.pull(null)
        assertEquals(listOf("a2"), first.envelopes.map { it.id })
        assertEquals(emptyList(), phoneB.pull(first.cursor).envelopes)

        // Un lot plus ancien arrive après coup (l'outil de synchro ne garantit pas l'ordre).
        phoneA.push(listOf(envelope("a1", "member-a", 10)))
        assertEquals(listOf("a1"), phoneB.pull(first.cursor).envelopes.map { it.id })
    }

    /** AJI-120 */
    @Test
    fun `a big push is cut into files the others can read, and an impossible entry is held back`() = runTest {
        val sent = List(500) { envelope("a$it", "member-a", it + 1L).copy(body = "é\"".repeat(6_700)) }
        val huge = envelope("trop", "member-a", 600).copy(body = "x".repeat(5 * 1024 * 1024))
        assertEquals(setOf("trop"), phoneA.push(sent + huge))
        val files = authorDir("member-a").listFiles()!!
        assertTrue(files.size > 1 && files.all { it.length() <= FolderSyncBackend.TARGET_BATCH_BYTES + 1 }, "${files.map { it.length() }}")
        assertEquals(sent, phoneB.pull(null).envelopes)
        phoneA.push(sent)
        assertEquals(files.size, authorDir("member-a").list()!!.size, "renvoyé, coupé pareil")
    }

    private val day = 86_400_000L

    @Test
    fun `the position stays small over the years, and a very late file is still read`() = runTest {
        val years = 1_700_000_000_000L
        repeat(1_000) { phoneA.push(listOf(envelope("a$it", "member-a", years + it * day))) }
        var cursor: SyncCursor? = null
        val read = mutableListOf<String>()
        do {
            val page = phoneB.pull(cursor, max = 70)
            read += page.envelopes.map { it.id }
            cursor = page.cursor
        } while (page.more)
        assertEquals(List(1_000) { "a$it" }.toSet(), read.toSet())
        assertEquals(1_000, read.size)
        assertTrue(cursor!!.value.length < 8_000, "${cursor.value.length} caractères, au lieu de 58 000")
        assertEquals(emptyList(), phoneB.pull(cursor).envelopes)

        // Un téléphone resté deux ans hors ligne : seule sa tranche est relue.
        phoneA.push(listOf(envelope("tard", "member-a", years + 100 * day + 1)))
        val late = phoneB.pull(cursor)
        assertTrue("tard" in late.envelopes.map { it.id })
        assertTrue(late.envelopes.size <= 13, "${late.envelopes.size} entrées relues")
        assertEquals(emptyList(), phoneB.pull(late.cursor).envelopes)
    }

    @Test
    fun `a position from an older version is understood, then shortened`() = runTest {
        val years = 1_700_000_000_000L
        repeat(100) { phoneA.push(listOf(envelope("a$it", "member-a", years + it * day))) }
        val old = authorDir("member-a").list()!!.sorted().joinToString("\n") { "member-a/$it" }
        val page = phoneB.pull(SyncCursor(old))
        assertEquals(emptyList(), page.envelopes)
        assertTrue(page.cursor.value.length < old.length / 2)
    }

    @Test
    fun `a damaged file in an old slice is retried without reading its neighbours again`() = runTest {
        val years = 1_700_000_000_000L
        repeat(60) { phoneA.push(listOf(envelope("a$it", "member-a", years + it * day))) }
        val damaged = authorDir("member-a").listFiles()!!.sorted()[5]
        val whole = damaged.readText()
        damaged.writeText("[{")
        val first = phoneB.pull(null)
        assertEquals(59, first.envelopes.size)
        assertEquals(emptyList(), phoneB.pull(first.cursor).envelopes)
        damaged.writeText(whole)
        assertEquals(listOf("a5"), phoneB.pull(first.cursor).envelopes.map { it.id })
    }

    @Test
    fun `a folder that is empty for a moment does not make everything be read again`() = runTest {
        phoneA.push(listOf(envelope("a1", "member-a", 1)))
        val cursor = phoneB.pull(null).cursor
        val journal = File(dir, "ajimi/$notebook/journal")
        val away = File(dir, "ailleurs")
        assertTrue(journal.renameTo(away))
        assertEquals(cursor, phoneB.pull(cursor).cursor)
        assertTrue(away.renameTo(journal))
        assertEquals(emptyList(), phoneB.pull(cursor).envelopes)
    }

    @Test
    fun `only the latest files of an author are read when there are too many`() = runTest {
        repeat(5) { phoneA.push(listOf(envelope("a$it", "member-a", it + 1L))) }
        val bounded = FolderSyncBackend(DirectoryFileStore(dir), notebook, maxFiles = 3)
        assertEquals(listOf("a2", "a3", "a4"), bounded.pull(null).envelopes.map { it.id })
    }

    @Test
    fun `sending again never replaces a batch that holds more`() = runTest {
        val a1 = envelope("a1", "member-a", 1)
        phoneA.push(listOf(a1, envelope("a2", "member-a", 2)))

        // Un autre téléphone renvoie l'entrée de A sans avoir la suite, puis recommence.
        repeat(2) { phoneB.push(listOf(a1)) }

        assertEquals(setOf("a1", "a2"), phoneB.pull(null).envelopes.map { it.id }.toSet())
        assertEquals(2, authorDir("member-a").list()!!.size)
        phoneA.push(listOf(a1, envelope("a2", "member-a", 2)))
        assertEquals(2, authorDir("member-a").list()!!.size)
    }

    @Test
    fun `conflict copies are read like other batches`() = runTest {
        phoneA.push(listOf(envelope("a1", "member-a", 1)))
        val original = authorDir("member-a").listFiles()!!.single()
        original.copyTo(File(original.parentFile, original.nameWithoutExtension + ".sync-conflict-20261208-ABC.json"))

        // Les doublons sont rendus tels quels : le journal les ignore par leur identifiant.
        assertEquals(listOf("a1", "a1"), phoneB.pull(null).envelopes.map { it.id })
    }

    @Test
    fun `a damaged batch is retried on the next pull`() = runTest {
        authorDir("member-a").mkdirs()
        val file = File(authorDir("member-a"), "000000000000001-00000-member-a.json")
        file.writeText("[{\"id\":")
        val first = phoneB.pull(null)
        assertEquals(emptyList(), first.envelopes)

        file.delete()
        phoneA.push(listOf(envelope("a1", "member-a", 1)))
        assertEquals(listOf("a1"), phoneB.pull(first.cursor).envelopes.map { it.id })
    }

    @Test
    fun `entries of another notebook and unsafe names are ignored`() = runTest {
        phoneA.push(listOf(envelope("a1", "member-a", 1).copy(notebookId = "autre")))
        File(dir, "ajimi/$notebook/journal/.hidden").mkdirs()
        File(dir, "ajimi/$notebook/journal/.hidden/x.json").writeText("[]")
        assertEquals(emptyList(), phoneB.pull(null).envelopes)
        assertFailsWith<IllegalArgumentException> { phoneA.push(listOf(envelope("x", "../evil", 1))) }
    }

    @Test
    fun `photos are shared by their hash and checked when read`() = runTest {
        val bytes = "webp".encodeToByteArray()
        val hash = Sha256.of(bytes)
        phoneA.putPhoto(hash, bytes)
        assertContentEquals(bytes, phoneB.getPhoto(hash))

        File(dir, "ajimi/$notebook/photos/$hash.webp").writeText("remplacée")
        assertNull(phoneB.getPhoto(hash))
        assertNull(phoneB.getPhoto("../../etc/passwd"))
        assertFailsWith<IllegalArgumentException> { phoneA.putPhoto(hash, "autre".encodeToByteArray()) }
    }

    @Test
    fun `a photo is listed then erased, and nothing else is`() = runTest {
        assertEquals(emptySet(), phoneA.photos())
        val bytes = "webp".encodeToByteArray()
        val other = "autre".encodeToByteArray()
        phoneA.putPhoto(Sha256.of(bytes), bytes)
        phoneA.putPhoto(Sha256.of(other), other)
        File(dir, "ajimi/$notebook/photos/notes.txt").writeText("posé là par quelqu'un")
        assertEquals(setOf(Sha256.of(bytes), Sha256.of(other)), phoneB.photos())

        phoneB.deletePhoto(Sha256.of(bytes))
        phoneB.deletePhoto(Sha256.of(bytes))
        assertEquals(setOf(Sha256.of(other)), phoneA.photos())
        assertNull(phoneA.getPhoto(Sha256.of(bytes)))
        assertTrue(File(dir, "ajimi/$notebook/photos/notes.txt").isFile)
        assertFailsWith<IllegalArgumentException> { phoneA.deletePhoto("../journal") }
    }

    @Test
    fun `pushing the same batch twice overwrites the same file`() = runTest {
        val batch = listOf(envelope("a1", "member-a", 1))
        phoneA.push(batch)
        phoneA.push(batch)
        assertEquals(1, authorDir("member-a").list()!!.size)
        assertTrue(phoneB.pull(null).envelopes.size == 1)
    }
}
