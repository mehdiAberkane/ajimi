package app.ajimi.domain.visit

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class VisitFormTest {

    @Test
    fun `prices are parsed in cents`() {
        assertEquals(2300L, Money.parse("23")?.cents)
        assertEquals(2350L, Money.parse("23,5")?.cents)
        assertEquals(2305L, Money.parse(" 23.05 € ")?.cents)
        assertEquals(Money.Parsed(null), Money.parse("  "))
        assertNull(Money.parse("-3"))
        assertNull(Money.parse("12,345"))
        assertNull(Money.parse("abc"))
        assertNull(Money.parse("999999"))
    }

    @Test
    fun `prices are formatted`() {
        assertEquals("23,50 €", Money.format(2350))
        assertEquals("23 €", Money.format(2300))
        assertEquals("0,05 €", Money.format(5))
        assertEquals("23,50", Money.input(2350))
        assertEquals("", Money.input(null))
    }

    @Test
    fun `a visit cannot be in the future`() {
        val today = 20_000L
        val ok = assertIs<VisitForm.Result.Valid>(VisitForm.validate(VisitDraft(today, "42", " Super "), today)).fields
        assertEquals(VisitFields(today, 4200, "Super"), ok)
        val errors = assertIs<VisitForm.Result.Invalid>(VisitForm.validate(VisitDraft(today + 5, "x"), today)).errors
        assertEquals(setOf(VisitError.FUTURE_DATE, VisitError.INVALID_PRICE), errors)
    }

    @Test
    fun `scores are 1 to 10`() {
        assertEquals(7.5, Score.average(listOf(9, 6)))
        assertEquals(9.0, Score.average(listOf(9, 0, 11)))
        assertNull(Score.average(emptyList()))
    }

    /** AJI-175 */
    @Test
    fun `a visit has a day, only a year, or nothing`() {
        val today = LocalDate.of(2026, 12, 30).toEpochDay()
        fun fields(day: Long, year: Int?) =
            (VisitForm.validate(VisitDraft(day, year = year), today) as? VisitForm.Result.Valid)?.fields?.let { it.dateEpochDay to it.year }
        assertEquals(VisitDate.UNKNOWN to 2022, fields(VisitDate.UNKNOWN, 2022))
        assertEquals(VisitDate.UNKNOWN to 2026, fields(VisitDate.UNKNOWN, 2026))
        assertEquals(VisitDate.UNKNOWN to null, fields(VisitDate.UNKNOWN, null))
        assertEquals(today to null, fields(today, 2022), "un jour suffit : l'année n'est pas gardée")
        assertNull(fields(VisitDate.UNKNOWN, 2027), "pas d'année à venir")

        assertEquals(2026, VisitDate.year(today, 2022), "le jour l'emporte")
        assertEquals(2022, VisitDate.year(VisitDate.UNKNOWN, 2022))
        assertNull(VisitDate.year(VisitDate.UNKNOWN, null))
        assertEquals(LocalDate.of(2022, 1, 1).toEpochDay(), VisitDate.sortDay(VisitDate.UNKNOWN, 2022))
    }
}
