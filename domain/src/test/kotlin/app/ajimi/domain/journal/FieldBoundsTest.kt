package app.ajimi.domain.journal

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class FieldBoundsTest {
    @Test
    fun `a day out of range is brought back instead of throwing`() {
        assertEquals(LocalDate.of(2100, 12, 31), FieldBounds.day(Long.MAX_VALUE))
        assertEquals(LocalDate.of(1900, 1, 1), FieldBounds.day(Long.MIN_VALUE))
        assertEquals(LocalDate.of(2026, 12, 8), FieldBounds.day(LocalDate.of(2026, 12, 8).toEpochDay()))
    }
}
