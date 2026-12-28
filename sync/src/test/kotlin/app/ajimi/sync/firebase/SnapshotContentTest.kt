package app.ajimi.sync.firebase

import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NewerCipherFormatException
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** L'instantané décompressé en flux, et borné (AJI-119). */
class SnapshotContentTest {
    private fun entry(n: Int, body: String = """{"name":"Chez \\"Lu\\" } ] { \\\\","é":"寿司🍣"}""") =
        SyncEnvelope("id-$n", "carnet", "membre", "horloge-$n", 1, body)

    private fun gzip(text: String) = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(text.encodeToByteArray()) }
    }.toByteArray()

    private fun reader(plain: ByteArray, limits: SnapshotLimits = SnapshotLimits()) = SnapshotReader("i", "carnet", plain, limits)

    @Test
    fun `entries come back identical, page by page or after a skip`() {
        val entries = List(25) { entry(it) }
        val plain = assertNotNull(SnapshotContent.encode(entries))
        assertEquals(entries, reader(plain).take(Int.MAX_VALUE))
        val pages = reader(plain)
        assertEquals(listOf(10, 10, 5, 0), List(4) { pages.take(10).size })
        val later = reader(plain).also { it.skip(20) }
        assertEquals(entries.drop(20), later.take(100))
        assertEquals(25, later.count)
        assertEquals(emptyList(), reader(plain).also { it.skip(99) }.take(1))
        assertEquals(emptyList(), reader(assertNotNull(SnapshotContent.encode(emptyList()))).take(1))
    }

    @Test
    fun `a few kilobytes that open into gigabytes are refused without filling the memory`() {
        // Un tampon répété : 64 Mo décompressés, sans les tenir ici non plus.
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { zip ->
            zip.write("""{"format":1,"entries":[""".encodeToByteArray())
            val one = """{"id":"a","authorId":"b","hlc":"c","schemaVersion":1,"body":"${"x".repeat(1_000)}"},""".encodeToByteArray()
            repeat(64_000) { zip.write(one) }
        }
        val bomb = out.toByteArray()
        assert(bomb.size < 1_000_000)
        val limits = SnapshotLimits(bytes = 5_000_000)
        val reader = reader(bomb, limits)
        assertFailsWith<SnapshotTooLargeException> { while (reader.take(500).isNotEmpty()) Unit }
        assertFailsWith<SnapshotTooLargeException> { reader(bomb, limits).skip(Int.MAX_VALUE) }
        assertFailsWith<SnapshotTooLargeException> { reader(bomb, SnapshotLimits(entries = 100)).take(101) }
        assertFailsWith<SnapshotTooLargeException> { reader(bomb, SnapshotLimits(entryBytes = 500)).next() }
    }

    @Test
    fun `what could not be read back is not written`() {
        val entries = List(10) { entry(it) }
        assertNull(SnapshotContent.encode(entries, SnapshotLimits(entries = 9)))
        assertNull(SnapshotContent.encode(entries, SnapshotLimits(bytes = 300)))
        assertNull(SnapshotContent.encode(entries, SnapshotLimits(entryBytes = 50)))
        val size = SnapshotLimits(bytes = 10_000)
        assertEquals(entries, reader(assertNotNull(SnapshotContent.encode(entries, size)), size).take(99))
    }

    @Test
    fun `damaged or unknown content is told apart from a newer format`() {
        assertFailsWith<NewerCipherFormatException> { reader(gzip("""{"format":2,"entries":{"tout":"autrement"}}""")) }
        assertFailsWith<NewerCipherFormatException> { reader(gzip("""{"format":12,"autre":[]}""")) }
        listOf("", "{}", "[]", """{"entries":[]}""", """{"format":1,"entries":{}}""", "x".repeat(500)).forEach {
            assertFailsWith<FirebaseUnavailableException>(it) { reader(gzip(it)) }
        }
        assertFailsWith<FirebaseUnavailableException> { reader("pas du gzip".encodeToByteArray()) }
        listOf("""{"format":1,"entries":[{"id":"a"}]}""", """{"format":1,"entries":[{"id":"a""", """{"format":1,"entries":[3]}""").forEach {
            assertFailsWith<FirebaseUnavailableException>(it) { reader(gzip(it)).next() }
        }
        val cut = assertNotNull(SnapshotContent.encode(List(500) { entry(it) })).let { it.copyOf(it.size / 2) }
        assertFailsWith<FirebaseUnavailableException> { reader(cut).take(500) }
    }
}
