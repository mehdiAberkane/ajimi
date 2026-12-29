package app.ajimi.domain.notify

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YearsAgoTest {
    private fun visit(name: String, day: String, average: Double? = null) =
        PastVisit(name, name, LocalDate.parse(day).toEpochDay(), average)

    private fun pick(today: String, vararg visits: PastVisit) = YearsAgo.pick(visits.toList(), LocalDate.parse(today))

    @Test
    fun `only the same day of an earlier year`() {
        assertNull(pick("2026-12-29", visit("Lu", "2026-12-29"), visit("Lu", "2025-12-28"), visit("Lu", "2025-11-29")))
        assertEquals(YearsAgoReminder("Lu", "Lu", 1), pick("2026-12-29", visit("Lu", "2025-12-29")))
    }

    @Test
    fun `the most recent year first, then the best score`() {
        val visits = arrayOf(visit("Vieux", "2020-12-29", 10.0), visit("Bien", "2024-12-29", 7.0), visit("Mieux", "2024-12-29", 9.0))
        assertEquals(YearsAgoReminder("Mieux", "Mieux", 2), pick("2026-12-29", *visits))
    }

    @Test
    fun `neither a bad memory, nor a visit without a date`() {
        assertNull(pick("2026-12-29", visit("Raté", "2025-12-29", 3.0)))
        assertNull(YearsAgo.pick(listOf(PastVisit("Lu", "Lu", 0, 9.0)), LocalDate.of(2026, 1, 1)))
    }

    @Test
    fun `a leap day comes back on the 28th`() {
        assertEquals(2, pick("2026-02-28", visit("Lu", "2024-02-29"))?.years)
        assertEquals(4, pick("2028-02-29", visit("Lu", "2024-02-29"))?.years)
    }
}
