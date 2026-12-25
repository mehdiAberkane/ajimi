package app.ajimi.data.outing

import app.ajimi.data.local.OutingEntity
import app.ajimi.data.local.OutingRow
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlannedRemindersTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2030, 6, 14).toEpochDay()
    private val now = ZonedDateTime.of(2030, 6, 14, 12, 0, 0, 0, zone).toInstant()

    private fun row(id: String, reminder: Int?, minute: Int = 20 * 60, resto: String? = null, title: String = "") =
        OutingRow(OutingEntity(id = id, title = title, dateEpochDay = day, minuteOfDay = minute, reminderMinutes = reminder), resto)

    @Test
    fun `only reminders still to come are planned`() {
        val planned = plannedReminders(
            listOf(
                row("a", 60, resto = "Takara"),
                row("b", null),
                row("c", 60, minute = 11 * 60, title = "Brunch"), // sortie passée
            ),
            zone,
            now,
        )
        assertEquals(listOf("a"), planned.map { it.outingId })
        assertEquals(ZonedDateTime.of(2030, 6, 14, 19, 0, 0, 0, zone).toInstant(), planned.single().at)
        assertEquals("Takara", planned.single().name)
        assertEquals(true, planned.single().hasPlace)
    }

    @Test
    fun `without a resto the title names the reminder`() {
        val reminder = plannedReminders(listOf(row("c", 60, title = "Anniversaire")), zone, now).single()
        assertEquals("Anniversaire", reminder.name)
        assertEquals(false, reminder.hasPlace)
    }

    @Test
    fun `a row with values out of range is skipped without stopping the others`() {
        val forged = OutingRow(
            OutingEntity(id = "x", dateEpochDay = Long.MAX_VALUE, minuteOfDay = Int.MIN_VALUE, reminderMinutes = Int.MAX_VALUE),
            null,
        )
        val tooFar = OutingRow(OutingEntity(id = "y", dateEpochDay = Long.MIN_VALUE, reminderMinutes = 60), null)
        assertEquals(listOf("a"), plannedReminders(listOf(forged, tooFar, row("a", 60)), zone, now).map { it.outingId })
    }
}

/** Seuls les rappels qui changent sont reposés (AJI-91). */
class ReminderChangesTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2030, 6, 14).toEpochDay()
    private val now = ZonedDateTime.of(2030, 6, 14, 12, 0, 0, 0, zone).toInstant()

    private fun planned(vararg rows: Pair<String, String?>) = plannedReminders(
        rows.map { (id, resto) ->
            OutingRow(OutingEntity(id = id, title = "Sortie", dateEpochDay = day, minuteOfDay = 20 * 60, reminderMinutes = 60), resto)
        },
        zone,
        now,
    )

    @Test
    fun `nothing moves when nothing changed, and only the changed reminder is posed again`() {
        val before = planned("a" to "Takara", "b" to null)
        val posed = before.associate { it.outingId to it.fingerprint() }
        assertTrue(reminderChanges(posed, before, now).isEmpty)

        val renamed = reminderChanges(posed, planned("a" to "Takara Ramen", "b" to null), now)
        assertEquals(listOf("a"), renamed.schedule.map { it.outingId })
        assertEquals(emptySet(), renamed.cancel)

        val removed = reminderChanges(posed, planned("a" to "Takara", "c" to null), now)
        assertEquals(setOf("b"), removed.cancel)
        assertEquals(listOf("c"), removed.schedule.map { it.outingId })
    }

    private fun outing(minute: Int, title: String = "Sortie", reminder: Int = 180) =
        listOf(OutingRow(OutingEntity(id = "a", title = title, dateEpochDay = day, minuteOfDay = minute, reminderMinutes = reminder), null))

    private fun at(hour: Int, minute: Int = 0) = ZonedDateTime.of(2030, 6, 14, hour, minute, 0, 0, zone).toInstant()

    private fun List<PlannedReminder>.posed() = associate { it.outingId to it.fingerprint() }

    @Test
    fun `an outing in two hours with a reminder three hours before is still reminded, once`() {
        val planned = plannedReminders(outing(20 * 60), zone, at(18))
        assertEquals(at(19), planned.single().at)
        assertEquals(planned, reminderChanges(emptyMap(), planned, at(18)).schedule)

        val later = plannedReminders(outing(20 * 60), zone, at(19, 30), planned.posed())
        assertTrue(reminderChanges(planned.posed(), later, at(19, 30)).isEmpty, "pas de second rappel à 19 h 45")
    }

    @Test
    fun `a reminder that rang does not ring again, even after a new name, but does for a new time`() {
        val posed = plannedReminders(outing(20 * 60), zone, at(12)).posed()
        val renamed = plannedReminders(outing(20 * 60, "Anniversaire"), zone, at(17, 30), posed)
        assertTrue(reminderChanges(posed, renamed, at(17, 30)).isEmpty)
        // Gardé en mémoire : le démarrage suivant ne rappelle pas non plus.
        val again = plannedReminders(outing(20 * 60, "Anniversaire"), zone, at(18), renamed.posed())
        assertTrue(reminderChanges(renamed.posed(), again, at(18)).isEmpty)

        val moved = plannedReminders(outing(20 * 60 + 15), zone, at(17, 30), posed)
        assertEquals(listOf(at(19, 15)), reminderChanges(posed, moved, at(17, 30)).schedule.map { it.at })

        val over = plannedReminders(outing(20 * 60), zone, at(20), posed)
        assertEquals(setOf("a"), reminderChanges(posed, over, at(20)).cancel)
    }

    @Test
    fun `another time zone poses the reminders again`() {
        val posed = plannedReminders(outing(20 * 60), zone, at(8)).posed()
        val inLondon = plannedReminders(outing(20 * 60), ZoneId.of("Europe/London"), at(8), posed)
        assertEquals(listOf(at(18)), reminderChanges(posed, inLondon, at(8)).schedule.map { it.at })
    }
}
