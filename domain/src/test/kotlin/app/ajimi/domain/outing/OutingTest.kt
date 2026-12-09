package app.ajimi.domain.outing

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class OutingTest {

    private val paris = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 12, 12)

    @Test
    fun `an outing needs a restaurant or a title`() {
        val invalid = OutingForm.validate(OutingDraft(date = day, title = "  "))
        assertEquals(OutingForm.Result.Invalid(setOf(OutingError.NOTHING_CHOSEN)), invalid)

        val valid = OutingForm.validate(OutingDraft(date = day, title = " Resto à choisir ", time = LocalTime.of(19, 30)))
        assertIs<OutingForm.Result.Valid>(valid)
        assertEquals("Resto à choisir", valid.fields.title)
        assertEquals(19 * 60 + 30, valid.fields.minuteOfDay)
        assertEquals(180, valid.fields.reminderMinutes)

        assertIs<OutingForm.Result.Valid>(OutingForm.validate(OutingDraft(restaurantId = "r1", date = day)))
    }

    @Test
    fun `long texts are refused`() {
        val result = OutingForm.validate(
            OutingDraft(date = day, title = "x".repeat(OutingForm.MAX_TITLE + 1), note = "y".repeat(OutingForm.MAX_NOTE + 1)),
        )
        assertEquals(OutingForm.Result.Invalid(setOf(OutingError.TITLE_TOO_LONG, OutingError.NOTE_TOO_LONG)), result)
    }

    @Test
    fun `the reminder comes before the outing, in the phone's time zone`() {
        val now = Instant.parse("2026-12-10T10:00:00Z")
        // 12 décembre 20 h à Paris = 19 h UTC ; trois heures avant : 16 h UTC.
        assertEquals(
            Instant.parse("2026-12-12T16:00:00Z"),
            OutingTime.reminderAt(day.toEpochDay(), 20 * 60, 180, paris, now),
        )
        assertEquals(
            Instant.parse("2026-12-11T19:00:00Z"),
            OutingTime.reminderAt(day.toEpochDay(), 20 * 60, Reminder.DAY_BEFORE.minutes, paris, now),
        )
        assertNull(OutingTime.reminderAt(day.toEpochDay(), 20 * 60, null, paris, now))
        // Déjà passé : pas de rappel.
        assertNull(OutingTime.reminderAt(day.toEpochDay(), 20 * 60, 180, paris, Instant.parse("2026-12-12T17:00:00Z")))
    }

    @Test
    fun `reminder choices map back from minutes`() {
        assertEquals(Reminder.DAY_BEFORE, Reminder.of(1440))
        assertEquals(Reminder.NONE, Reminder.of(null))
        assertEquals(Reminder.NONE, Reminder.of(7))
    }

    @Test
    fun `the month grid starts on Monday and pads with empty cells`() {
        val weeks = MonthGrid.of(YearMonth.of(2026, 12))
        // Le 1er décembre 2026 est un mardi ; le 31 un jeudi.
        assertEquals(listOf(null, LocalDate.of(2026, 12, 1)), weeks.first().take(2))
        assertEquals(LocalDate.of(2026, 12, 31), weeks.last()[3])
        assertNull(weeks.last()[4])
        assertEquals(5, weeks.size)
        assertEquals(31, weeks.flatten().count { it != null })
    }
}
