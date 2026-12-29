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
    }

    @Test
    fun `the reminder follows the clock change`() {
        val before = Instant.parse("2026-03-01T00:00:00Z")
        // Le 29 mars 2026, Paris passe de 2 h à 3 h : midi est à 10 h UTC, et la veille à la même heure, un jour de 24 h plus tôt.
        val spring = LocalDate.of(2026, 3, 29).toEpochDay()
        assertEquals(Instant.parse("2026-03-29T07:00:00Z"), OutingTime.reminderAt(spring, 12 * 60, 180, paris, before))
        assertEquals(
            Instant.parse("2026-03-28T10:00:00Z"),
            OutingTime.reminderAt(spring, 12 * 60, Reminder.DAY_BEFORE.minutes, paris, before),
        )
        // 2 h 30 n'existe pas ce jour-là : la sortie est à 3 h 30.
        assertEquals(Instant.parse("2026-03-29T01:30:00Z"), OutingTime.start(spring, 150, paris))
        // Le 25 octobre, 2 h 30 existe deux fois : la première.
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), OutingTime.start(LocalDate.of(2026, 10, 25).toEpochDay(), 150, paris))
    }

    @Test
    fun `too late for the chosen reminder, a shorter one takes over`() {
        fun at(minutes: Int?, now: String) = OutingTime.reminderAt(day.toEpochDay(), 20 * 60, minutes, paris, Instant.parse(now))
        fun late(minutes: Int?, now: String) = OutingTime.lateReminder(day.toEpochDay(), 20 * 60, minutes, paris, Instant.parse(now))

        // 20 h à Paris = 19 h UTC. Créée deux heures avant, « 3 h avant » devient « 1 h avant ».
        assertEquals(Instant.parse("2026-12-12T18:00:00Z"), at(180, "2026-12-12T17:00:00Z"))
        assertEquals(LateReminder(60), late(180, "2026-12-12T17:00:00Z"))
        assertEquals(LateReminder(180), late(1440, "2026-12-12T09:00:00Z"))
        assertEquals(LateReminder(15), late(60, "2026-12-12T18:30:00Z"))
        // À dix minutes de la sortie, aucun rappel, et on le dit.
        assertNull(at(180, "2026-12-12T18:50:00Z"))
        assertEquals(LateReminder(null), late(180, "2026-12-12T18:50:00Z"))
        // À l'heure, sans rappel, ou sortie passée : rien à dire.
        assertNull(late(180, "2026-12-12T15:00:00Z"))
        assertNull(late(null, "2026-12-12T17:00:00Z"))
        assertNull(late(180, "2026-12-12T20:00:00Z"))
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
