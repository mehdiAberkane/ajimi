package app.ajimi.domain.hours

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClosuresTest {
    private val august = "2027-08-01/2027-08-15"
    private val oneDay = "2027-09-03/2027-09-03"

    private fun day(text: String) = LocalDate.parse(text)

    @Test
    fun `a place is closed from the first day to the last, and only then`() {
        val closures = listOf(oneDay, august)
        assertNull(Closures.on(closures, day("2027-07-31")))
        assertEquals(day("2027-08-15"), Closures.on(closures, day("2027-08-01"))?.last)
        assertEquals(august, Closures.on(closures, day("2027-08-15"))?.wire)
        assertNull(Closures.on(closures, day("2027-08-16")))
        assertEquals(oneDay, Closures.on(closures, day("2027-09-03"))?.wire)
        // Pas de répétition d'une année sur l'autre.
        assertNull(Closures.on(closures, day("2028-08-10")))
    }

    @Test
    fun `what cannot be read is ignored`() {
        val wires = listOf("", "août", "2027-02-30/2027-03-01", "2027-08-15/2027-08-01", "2027-08-01", "$august/", august, august)
        assertEquals(listOf(august), Closures.parse(wires).map(Closure::wire))
    }

    @Test
    fun `periods that touch or overlap become one, and the nearest come first`() {
        val wires = listOf(oneDay, "2027-08-16/2027-08-20", august, "2027-08-10/2027-08-12")
        assertEquals(listOf("2027-08-01/2027-08-20", oneDay), Closures.clean(wires))
        val many = (1L..30L).map { Closure(day("2027-01-01").plusDays(it * 3), day("2027-01-01").plusDays(it * 3)).wire }
        assertEquals(many.take(Closures.MAX_COUNT), Closures.clean(many.reversed()))
    }

    @Test
    fun `adding a period forgets those already over`() {
        val christmas = Closure(day("2027-12-24"), day("2027-12-26"))
        assertEquals(listOf(oneDay, christmas.wire), Closures.add(listOf(august, oneDay), christmas, day("2027-08-16")))
        assertEquals(listOf(august, oneDay), Closures.upcoming(listOf(august, oneDay), day("2027-08-15")).map(Closure::wire))
        assertEquals(Closures.WIRE_LENGTH, christmas.wire.length)
    }
}
