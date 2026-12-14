package app.ajimi.ui.outing

import app.ajimi.domain.outing.OutingDraft
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class PhoneEventTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val draft =
        OutingDraft(title = " Anniversaire ", date = LocalDate.of(2030, 6, 14), time = LocalTime.of(23, 0), note = " table ")

    @Test
    fun `the event lasts two hours, past midnight if needed`() {
        val event = phoneEvent(draft, "Chez Lu", "12 rue des Lilas", zone)
        assertEquals("Chez Lu", event.title)
        assertEquals("12 rue des Lilas", event.location)
        assertEquals("table", event.note)
        assertEquals(ZonedDateTime.of(2030, 6, 14, 23, 0, 0, 0, zone).toInstant().toEpochMilli(), event.startMillis)
        assertEquals(ZonedDateTime.of(2030, 6, 15, 1, 0, 0, 0, zone).toInstant().toEpochMilli(), event.endMillis)
    }

    @Test
    fun `without a resto the outing's own title is used`() {
        assertEquals("Anniversaire", phoneEvent(draft, null, "", zone).title)
    }
}
