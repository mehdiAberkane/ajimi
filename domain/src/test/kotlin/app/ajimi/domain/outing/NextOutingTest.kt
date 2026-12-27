package app.ajimi.domain.outing

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NextOutingTest {
    private val day = LocalDate.of(2026, 12, 26)
    private val today = day.toEpochDay()
    private fun at(hour: Int, minute: Int = 0): LocalDateTime = day.atTime(hour, minute)

    @Test
    fun `an outing stays three hours, never past midnight`() {
        assertFalse(NextOuting.isOver(today, 12 * 60, at(14, 59)))
        assertTrue(NextOuting.isOver(today, 12 * 60, at(15)))
        assertFalse(NextOuting.isOver(today, 22 * 60, at(23, 59)))
        assertTrue(NextOuting.isOver(today, 22 * 60, day.plusDays(1).atStartOfDay()))
        assertFalse(NextOuting.isOver(today + 1, 0, at(23, 59)))
    }

    @Test
    fun `the next change is the end of the outing or midnight`() {
        val midnight = day.plusDays(1).atStartOfDay()
        assertEquals(at(15), NextOuting.nextChange(today, 12 * 60, at(9)))
        assertEquals(midnight, NextOuting.nextChange(today, 22 * 60, at(9)))
        assertEquals(midnight, NextOuting.nextChange(today + 3, 12 * 60, at(9)))
        assertEquals(midnight, NextOuting.nextChange(null, 0, at(9)))
        assertEquals(midnight.plusDays(1), NextOuting.nextChange(null, 0, midnight))
    }

    @Test
    fun `an unreadable day or hour does not crash`() {
        assertFalse(NextOuting.isOver(Long.MAX_VALUE, 99_999, at(9)))
        assertEquals(day.plusDays(1).atStartOfDay(), NextOuting.nextChange(Long.MAX_VALUE, -5, at(9)))
    }
}
