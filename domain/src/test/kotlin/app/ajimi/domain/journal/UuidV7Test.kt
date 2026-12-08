package app.ajimi.domain.journal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UuidV7Test {

    @Test
    fun `has the version 7 layout`() {
        repeat(100) { assertTrue(UuidV7.isValid(UuidV7.generate()), "format UUIDv7") }
    }

    @Test
    fun `embeds the timestamp so ids sort by creation time`() {
        val early = UuidV7.generate(nowMillis = 1_700_000_000_000)
        val late = UuidV7.generate(nowMillis = 1_700_000_000_001)
        assertTrue(early < late)
        assertEquals("018bcfe5-6800", early.substring(0, 13))
    }

    @Test
    fun `ids are unique`() {
        val ids = List(10_000) { UuidV7.generate(nowMillis = 42) }
        assertEquals(ids.size, ids.toSet().size)
    }
}
