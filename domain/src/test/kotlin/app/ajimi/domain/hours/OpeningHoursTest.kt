package app.ajimi.domain.hours

import java.time.DayOfWeek
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpeningHoursTest {

    // Le 7 décembre 2026 est un lundi.
    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, 7 + day, hour, minute)

    @Test
    fun `OSM hours are read and give open or closed`() {
        val h = OpeningHours.parse("Mo-Fr 12:00-14:30,19:00-22:30; Sa 19:00-23:00")!!
        assertTrue(h.isOpen(at(0, 12, 30)))
        assertFalse(h.isOpen(at(0, 15)))
        assertTrue(h.isOpen(at(4, 22, 29)))
        assertFalse(h.isOpen(at(4, 22, 30)))
        assertFalse(h.isOpen(at(5, 13)))
        assertTrue(h.isOpen(at(5, 20)))
        assertFalse(h.isOpen(at(6, 20)))
    }

    @Test
    fun `French days, h separators and spaces are accepted and written back as OSM`() {
        val h = OpeningHours.parse("Lu - Ve 12h-14h30 , 19h-22h30 ; samedi 19h-23h")!!
        assertEquals("Mo-Fr 12:00-14:30,19:00-22:30; Sa 19:00-23:00", h.toOsm())
    }

    @Test
    fun `hours past midnight stay open the next night`() {
        val h = OpeningHours.parse("Fr,Sa 19:00-02:00")!!
        assertTrue(h.isOpen(at(5, 1, 30)))
        assertTrue(h.isOpen(at(6, 1, 59)))
        assertFalse(h.isOpen(at(6, 2)))
        assertFalse(h.isOpen(at(4, 1)))
        assertEquals("Fr,Sa 19:00-02:00", h.toOsm())
    }

    @Test
    fun `a later rule replaces the days it names`() {
        val h = OpeningHours.parse("Mo-Su 12:00-22:00; Tu off")!!
        assertEquals(emptyList(), h.week[DayOfWeek.TUESDAY])
        assertEquals("Mo 12:00-22:00; We-Su 12:00-22:00", h.toOsm())
    }

    @Test
    fun `times alone apply every day, and 24 7 is always open`() {
        assertEquals("Mo-Su 11:00-23:00", OpeningHours.parse("11:00-23:00")!!.toOsm())
        val always = OpeningHours.parse("24/7")!!
        assertTrue(always.isOpen(at(3, 4)))
        assertEquals("24/7", always.toOsm())
    }

    /** AJI-143 */
    @Test
    fun `common OpenStreetMap writings are understood`() {
        val holidays = OpeningHours.parse("Mo-Sa 12:00-14:00,19:00-22:30; PH off")!!
        assertEquals("Mo-Sa 12:00-14:00,19:00-22:30", holidays.toOsm())
        assertTrue(holidays.holidays)
        assertTrue(holidays.isOpen(at(0, 13)))
        assertEquals("Mo-Fr 12:00-14:00; Sa 19:00-23:00", OpeningHours.parse("Mo-Fr 12:00-14:00, Sa 19:00-23:00")!!.toOsm())
        assertEquals("Mo-Fr 12:00-14:00", OpeningHours.parse("Mon-Fri 12:00-14:00")!!.toOsm())
        assertEquals("Mo-Fr 12:00-14:00; Su 12:00-15:00", OpeningHours.parse("Lu-Ve 12h-14h, dimanche 12h-15h")!!.toOsm())
    }

    @Test
    fun `holidays leave the week alone`() {
        assertEquals("Mo-Sa 12:00-14:00", OpeningHours.parse("Mo-Su 12:00-14:00; PH,Su off")!!.toOsm())
        assertEquals("Mo-Fr 12:00-14:00", OpeningHours.parse("PH off; Mo-Fr 12:00-14:00; SH 10:00-12:00")!!.toOsm())
        assertFalse(OpeningHours.parse("Mo-Fr 12:00-14:00")!!.holidays)
    }

    @Test
    fun `after a comma a rule adds to the days, after a semicolon it replaces`() {
        assertEquals("Mo-Th 12:00-14:00; Fr 12:00-14:00,19:00-23:00", OpeningHours.parse("Mo-Fr 12:00-14:00, Fr 19:00-23:00")!!.toOsm())
        assertEquals("Mo-Th 12:00-14:00; Fr 19:00-23:00", OpeningHours.parse("Mo-Fr 12:00-14:00; Fr 19:00-23:00")!!.toOsm())
        assertEquals("Mo-We 12:00-14:00; Fr 12:00-14:00", OpeningHours.parse("Mo-Fr 12:00-14:00, Th off")!!.toOsm())
        assertEquals("Mo,Tu 12:00-14:00; Th 12:00-14:00", OpeningHours.parse("Mon,Tue,Thu 12:00-14:00")!!.toOsm())
    }

    @Test
    fun `what cannot be read gives null`() {
        assertNull(OpeningHours.parse(""))
        assertNull(OpeningHours.parse("PH off"))
        assertNull(OpeningHours.parse("Mo-Fr 12:00-14:00, Janvier off"))
        assertNull(OpeningHours.parse("Jan-Mar Mo 10:00-12:00"))
        assertNull(OpeningHours.parse("Mo-Fr"))
        assertNull(OpeningHours.parse("Mo 25:00-26:00"))
        assertNull(OpeningHours.parse("sunrise-sunset"))
    }
}
