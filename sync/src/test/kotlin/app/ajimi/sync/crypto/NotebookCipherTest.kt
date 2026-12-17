package app.ajimi.sync.crypto

import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncEnvelope
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class NotebookCipherTest {
    private val notebook = "01900000-0000-7000-8000-000000000001"
    private val member = "01900000-0000-7000-8000-000000000003"
    private val envelope = SyncEnvelope(
        id = "01900000-0000-7000-8000-000000000002",
        notebookId = notebook,
        authorId = member,
        hlc = "001700000000000-00000-$member",
        schemaVersion = 1,
        body = """{"name":"Chez Test, déjà 味見"}""",
    )
    private val header = envelope.copy(body = "")
    private val photo = "photo".encodeToByteArray()
    private val sha = Sha256.of(photo)
    private val cipher = NotebookCipher(NotebookKey.generate(), notebook)

    @Test
    fun `an entry and a photo come back as they were`() {
        assertEquals(envelope, cipher.openEntry(header, cipher.sealEntry(envelope)))
        assertContentEquals(photo, cipher.openPhoto(sha, cipher.sealPhoto(sha, photo)))
    }

    @Test
    fun `sealed content shows nothing of the text and never repeats`() {
        val sealed = cipher.sealEntry(envelope)
        assertFalse("Chez Test" in sealed.toString(Charsets.ISO_8859_1))
        assertEquals(envelope.body.encodeToByteArray().size + NotebookCipher.OVERHEAD, sealed.size)
        assertEquals(200, List(200) { cipher.sealEntry(envelope).toList() }.toSet().size)
    }

    @Test
    fun `another key opens nothing`() {
        val other = NotebookCipher(NotebookKey.generate(), notebook)
        assertNull(other.openEntry(header, cipher.sealEntry(envelope)))
        assertNull(other.openPhoto(sha, cipher.sealPhoto(sha, photo)))
        assertNotEquals(cipher.photoName(sha), other.photoName(sha))
    }

    @Test
    fun `a single changed byte is refused, wherever it is`() {
        val sealed = cipher.sealEntry(envelope)
        // L'octet 0 est la version, traitée à part.
        for (i in 1 until sealed.size) {
            val altered = sealed.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertNull(cipher.openEntry(header, altered), "octet $i")
        }
        for (size in 0 until sealed.size) assertNull(cipher.openEntry(header, sealed.copyOf(size)), "coupé à $size")
    }

    @Test
    fun `an entry moved under another author, date, id, version or notebook is refused`() {
        val sealed = cipher.sealEntry(envelope)
        val other = "01900000-0000-7000-8000-000000000009"
        listOf(
            header.copy(authorId = other),
            header.copy(hlc = "001700000000001-00000-$member"),
            header.copy(id = other),
            header.copy(schemaVersion = 2),
            header.copy(notebookId = other),
        ).forEach { assertNull(cipher.openEntry(it, sealed), it.toString()) }
        assertFailsWith<IllegalArgumentException> { cipher.sealEntry(envelope.copy(notebookId = other)) }
    }

    @Test
    fun `a photo does not pass for another one, nor for an entry`() {
        val otherSha = Sha256.of("autre".encodeToByteArray())
        val sealed = cipher.sealPhoto(sha, photo)
        assertNull(cipher.openPhoto(otherSha, sealed))
        assertNull(cipher.openEntry(header, sealed))
        assertNull(cipher.openPhoto(sha, cipher.sealEntry(envelope)))
        assertFailsWith<IllegalArgumentException> { cipher.sealPhoto(otherSha, photo) }
        assertFailsWith<IllegalArgumentException> { cipher.photoName("../x") }
    }

    @Test
    fun `content from a newer Ajimi is not mistaken for damage`() {
        val newer = cipher.sealEntry(envelope).also { it[0] = 2 }
        assertFailsWith<NewerCipherFormatException> { cipher.openEntry(header, newer) }
        assertNull(cipher.openEntry(header, cipher.sealEntry(envelope).also { it[0] = 0 }))
    }

    /** Calculé par une autre implémentation (module crypto de Node) : le format ne doit plus bouger. */
    @Test
    fun `format 1 is frozen`() {
        val key = checkNotNull(NotebookKey.parse(Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { it.toByte() })))
        val frozen = NotebookCipher(key, notebook)
        val entry = "AQABAgMEBQYHCAkKC++I/E5AXK3E/d5YzvtLNYy3Sydip4/cIL/GIu5AGoZ3KgkPr4ewQ4hAl7adVnI8PnCGHA=="
        assertEquals(envelope, frozen.openEntry(header, Base64.getDecoder().decode(entry)))
        assertContentEquals(photo, frozen.openPhoto(sha, Base64.getDecoder().decode("AQABAgMEBQYHCAkKC8aDwaPcmrVmI1N1RnLTvukdC3kFTQ==")))
        assertEquals("f3be2fec8874513682dcd0c2af2fa42d8ec72f9db6e60b3a67e861ae28663a4b", frozen.photoName(sha))
    }
}

class NotebookKeyTest {
    @Test
    fun `a key travels as text and back`() {
        val key = NotebookKey.generate()
        assertEquals(key, NotebookKey.parse(key.encode()))
        assertEquals(key.hashCode(), NotebookKey.parse(key.encode()).hashCode())
        assertNotEquals(key, NotebookKey.generate())
    }

    @Test
    fun `malformed text is not a key`() {
        val text = NotebookKey.generate().encode()
        // Le dernier caractère ne porte que 4 bits utiles : « B » en ajouterait que la clé n'a pas.
        listOf("", "clé", text.dropLast(1), text + "A", " $text", text.dropLast(1) + "B", text.dropLast(1) + "=")
            .forEach { assertNull(NotebookKey.parse(it), it) }
    }

    @Test
    fun `a key never shows up in a message`() {
        val key = NotebookKey.generate()
        assertFalse(key.encode() in "$key")
    }
}
