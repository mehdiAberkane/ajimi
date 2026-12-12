package app.ajimi.domain.journal

import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FieldBoundsTest {
    @Test
    fun `a day out of range is brought back instead of throwing`() {
        assertEquals(LocalDate.of(2100, 12, 31), FieldBounds.day(Long.MAX_VALUE))
        assertEquals(LocalDate.of(1900, 1, 1), FieldBounds.day(Long.MIN_VALUE))
        assertEquals(LocalDate.of(2026, 12, 8), FieldBounds.day(LocalDate.of(2026, 12, 8).toEpochDay()))
    }

    @Test
    fun `place status, phone and booking link are bounded`() {
        fun accepts(field: String, value: String) = FieldBounds.accepts(EntityType.RESTAURANT, mapOf(field to JsonPrimitive(value)))
        assertTrue(accepts("placeStatus", "closed"))
        assertTrue(accepts("placeStatus", "moved"))
        assertFalse(accepts("placeStatus", "x".repeat(21)))
        assertTrue(accepts("phone", "+33 1 99 00 00 00"))
        assertFalse(accepts("phone", "1".repeat(31)))
        assertTrue(accepts("bookingUrl", "https://exemple.fr"))
        assertFalse(accepts("bookingUrl", "h".repeat(2001)))
    }
}
