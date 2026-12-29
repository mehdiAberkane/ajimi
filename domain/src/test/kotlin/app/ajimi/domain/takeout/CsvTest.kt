package app.ajimi.domain.takeout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CsvTest {
    private fun rows(text: String, separator: Char = ',') = Csv.parse(text, 100, separator)

    @Test
    fun `quotes keep separators, line breaks and doubled quotes`() {
        assertEquals(listOf(listOf("a,b", "dit \"oui\"", "deux\nlignes")), rows("\"a,b\",\"dit \"\"oui\"\"\",\"deux\nlignes\""))
        assertEquals(listOf(listOf("a,b", "c")), rows("a,b;c", ';'))
    }

    @Test
    fun `every kind of line ending ends a row, the last one is optional`() {
        val expected = listOf(listOf("a", "b"), listOf("c", ""))
        listOf("a,b\nc,", "a,b\r\nc,\r\n", "a,b\rc,\n").forEach { assertEquals(expected, rows(it), it) }
        assertEquals(emptyList(), rows(""))
    }

    @Test
    fun `an unclosed quote takes the rest, without failing`() {
        assertEquals(listOf(listOf("a", "b,c\nd")), rows("a,\"b,c\nd"))
    }

    @Test
    fun `too many rows are refused`() {
        assertEquals(2, Csv.parse("a\nb", 2)?.size)
        assertNull(Csv.parse("a\nb\nc", 2))
        assertNull(Csv.parse("a\nb\nc\n", 2))
    }
}
