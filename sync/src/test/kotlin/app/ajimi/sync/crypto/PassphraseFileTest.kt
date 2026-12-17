package app.ajimi.sync.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PassphraseFileTest {
    private val phrase = "tomate cheval orage"
    private val block = PassphraseFile.BLOCK_SIZE
    private val headerSize = 26

    private fun seal(plain: ByteArray, phrase: String = this.phrase): ByteArray {
        val out = ByteArrayOutputStream()
        PassphraseFile.create(phrase, 100_000).seal(out).use { sealed ->
            // Par morceaux irréguliers, comme un zip.
            var from = 0
            while (from < plain.size) {
                val count = minOf(50_001, plain.size - from)
                sealed.write(plain, from, count)
                from += count
            }
        }
        return out.toByteArray()
    }

    private fun open(sealed: ByteArray, phrase: String = this.phrase): ByteArray {
        val input: InputStream = ByteArrayInputStream(sealed)
        return assertNotNull(PassphraseFile.readHeader(input)).unlock(phrase).open(input).readBytes()
    }

    @Test
    fun `a file comes back identical with its phrase`() {
        for (size in listOf(0, 1, block - 1, block, block + 1, 3 * block, 3 * block + 7)) {
            val plain = Random(size).nextBytes(size)
            assertContentEquals(plain, open(seal(plain)), "$size octets")
        }
    }

    @Test
    fun `one byte at a time works too`() {
        val out = ByteArrayOutputStream()
        val file = PassphraseFile.create(phrase, 100_000)
        file.seal(out).apply {
            "Chez Lu".encodeToByteArray().forEach { write(it.toInt()) }
            flush()
            close()
            close()
        }
        val input = ByteArrayInputStream(out.toByteArray()).also { PassphraseFile.readHeader(it) }
        val opened = file.open(input)
        assertEquals("Chez Lu", generateSequence { opened.read().takeIf { it >= 0 }?.toByte() }.toList().toByteArray().decodeToString())
    }

    @Test
    fun `another phrase does not open it`() {
        val sealed = seal(ByteArray(10))
        assertTrue(assertFailsWith<SealedFileException> { open(sealed, "tomate cheval orange") }.atStart)
        assertTrue(assertFailsWith<SealedFileException> { open(sealed, "Tomate cheval orage") }.atStart)
    }

    @Test
    fun `keyboard accents and stray spaces do not matter`() {
        val sealed = seal(byteArrayOf(1), "é tomate cheval")
        assertContentEquals(byteArrayOf(1), open(sealed, "  é  tomate cheval "))
    }

    @Test
    fun `any altered byte is refused`() {
        val sealed = seal(ByteArray(100))
        // Les cinq premiers octets disent de quel fichier il s'agit, le sixième sa version, les trois suivants bornent les tours.
        for (i in 9 until sealed.size step 5) {
            val altered = sealed.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertFailsWith<SealedFileException>("octet $i") { open(altered) }
        }
    }

    @Test
    fun `a cut, extended or reordered file is refused`() {
        val sealed = seal(Random(1).nextBytes(3 * block))
        val size = block + 16
        val blocks = (0..2).map { sealed.copyOfRange(headerSize + it * size, headerSize + (it + 1) * size) }
        val header = sealed.copyOf(headerSize)
        assertContentEquals(sealed, header + blocks[0] + blocks[1] + blocks[2])
        val cases = mapOf(
            "coupé entre deux blocs" to header + blocks[0] + blocks[1],
            "coupé au milieu" to sealed.copyOf(sealed.size - 1),
            "rallongé" to sealed + 0,
            "un bloc en trop" to sealed + blocks[2],
            "réordonné" to header + blocks[0] + blocks[2] + blocks[1],
            "sans le premier" to header + blocks[1] + blocks[2],
            "vide" to header,
        )
        cases.forEach { (why, bytes) -> assertFailsWith<SealedFileException>(why) { open(bytes) } }
        assertFalse(assertFailsWith<SealedFileException> { open(header + blocks[0] + blocks[1]) }.atStart)
    }

    @Test
    fun `other files are recognised`() {
        fun header(bytes: ByteArray) = PassphraseFile.readHeader(ByteArrayInputStream(bytes))
        assertNull(header(ByteArray(0)))
        assertNull(header("PK".encodeToByteArray() + ByteArray(100)))
        val sealed = seal(ByteArray(1))
        assertNull(header(sealed.copyOf(headerSize - 1)))
        assertNull(header(sealed.copyOf().also { it[5] = 0 }))
        assertFailsWith<NewerCipherFormatException> { header(sealed.copyOf().also { it[5] = 2 }) }
        assertNull(header(sealed.copyOf().also { it[6] = 0x7f }), "des heures de calcul")
        assertNull(header(sealed.copyOf().also { it[7] = 0 }), "clé trop facile à deviner")
    }

    @Test
    fun `a short phrase is refused and two files never share a key`() {
        assertFalse(PassphraseFile.isLongEnough("  a         b  "))
        assertTrue(PassphraseFile.isLongEnough("douze signes"))
        assertFailsWith<IllegalArgumentException> { PassphraseFile.create("trop court") }
        assertFalse(seal(ByteArray(10)).contentEquals(seal(ByteArray(10))))
    }
}
