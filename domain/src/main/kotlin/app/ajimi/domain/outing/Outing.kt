package app.ajimi.domain.outing

import app.ajimi.domain.journal.FieldBounds
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Une sortie prévue, partagée entre les membres du carnet : un resto du carnet (ou un simple titre,
 * « resto à choisir »), un jour, une heure, et un rappel par notification.
 */
data class OutingFields(
    /** Vide : pas encore de resto choisi, c'est [title] qui nomme la sortie. */
    val restaurantId: String,
    val title: String,
    val dateEpochDay: Long,
    val minuteOfDay: Int,
    val note: String,
    /** Minutes avant la sortie ; `null` : pas de rappel. */
    val reminderMinutes: Int?,
)

/** Les rappels proposés. */
enum class Reminder(val minutes: Int?) {
    NONE(null),
    ONE_HOUR(60),
    THREE_HOURS(180),
    DAY_BEFORE(24 * 60),
    ;

    companion object {
        val DEFAULT = THREE_HOURS
        fun of(minutes: Int?): Reminder = entries.firstOrNull { it.minutes == minutes } ?: NONE
    }
}

data class OutingDraft(
    val restaurantId: String = "",
    val title: String = "",
    val date: LocalDate,
    val time: LocalTime = DEFAULT_TIME,
    val note: String = "",
    val reminder: Reminder = Reminder.DEFAULT,
) {
    companion object {
        val DEFAULT_TIME: LocalTime = LocalTime.of(20, 0)
    }
}

enum class OutingError { NOTHING_CHOSEN, TITLE_TOO_LONG, NOTE_TOO_LONG }

object OutingForm {
    const val MAX_TITLE = 100
    const val MAX_NOTE = 500

    /** @return les champs à enregistrer, ou les erreurs à montrer. */
    fun validate(draft: OutingDraft): Result {
        val title = draft.title.trim()
        val note = draft.note.trim()
        val errors = buildSet {
            if (draft.restaurantId.isBlank() && title.isEmpty()) add(OutingError.NOTHING_CHOSEN)
            if (title.length > MAX_TITLE) add(OutingError.TITLE_TOO_LONG)
            if (note.length > MAX_NOTE) add(OutingError.NOTE_TOO_LONG)
        }
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        return Result.Valid(
            OutingFields(
                restaurantId = draft.restaurantId,
                title = title,
                dateEpochDay = draft.date.toEpochDay(),
                minuteOfDay = draft.time.toSecondOfDay() / 60,
                note = note,
                reminderMinutes = draft.reminder.minutes,
            ),
        )
    }

    sealed interface Result {
        data class Valid(val fields: OutingFields) : Result
        data class Invalid(val errors: Set<OutingError>) : Result
    }
}

/** Trop tard pour le rappel choisi : il arrivera [minutes] avant la sortie, ou pas du tout (`null`). */
data class LateReminder(val minutes: Int?)

object OutingTime {
    const val MINUTES_PER_DAY = 24 * 60

    fun time(minuteOfDay: Int): LocalTime = LocalTime.ofSecondOfDay(minuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1) * 60L)

    /** Le moment de la sortie, dans le fuseau du téléphone. */
    fun start(dateEpochDay: Long, minuteOfDay: Int, zone: ZoneId): Instant =
        FieldBounds.day(dateEpochDay).atTime(time(minuteOfDay)).atZone(zone).toInstant()

    /** Les délais de secours, en minutes, pour une sortie prévue trop tard pour le rappel choisi. */
    private val SHORTER = listOf(180, 60, 15)

    /** Le délai choisi, puis les plus courts qui peuvent le remplacer ; vide sans rappel, ou hors des valeurs de l'app. */
    private fun leads(reminderMinutes: Int?): List<Int> {
        if (reminderMinutes == null || reminderMinutes !in 0..FieldBounds.MAX_REMINDER_MINUTES) return emptyList()
        return listOf(reminderMinutes) + SHORTER.filter { it < reminderMinutes }
    }

    /** Les moments où la sortie peut être rappelée, du préféré au dernier recours. */
    fun reminderTimes(dateEpochDay: Long, minuteOfDay: Int, reminderMinutes: Int?, zone: ZoneId): List<Instant> {
        val start = start(dateEpochDay, minuteOfDay, zone)
        return leads(reminderMinutes).map { start.minusSeconds(it * 60L) }
    }

    /** Quand rappeler la sortie : au délai choisi, sinon à un plus court ; `null` sans rappel, ou s'il est trop tard pour tous. */
    fun reminderAt(dateEpochDay: Long, minuteOfDay: Int, reminderMinutes: Int?, zone: ZoneId, now: Instant): Instant? =
        reminderTimes(dateEpochDay, minuteOfDay, reminderMinutes, zone).firstOrNull { it.isAfter(now) }

    /** Ce que devient le rappel choisi s'il est déjà trop tard pour lui ; `null` s'il est à l'heure, sans objet, ou la sortie passée. */
    fun lateReminder(dateEpochDay: Long, minuteOfDay: Int, reminderMinutes: Int?, zone: ZoneId, now: Instant): LateReminder? {
        val start = start(dateEpochDay, minuteOfDay, zone)
        if (reminderMinutes == null || !start.isAfter(now)) return null
        val lead = leads(reminderMinutes).firstOrNull { start.minusSeconds(it * 60L).isAfter(now) }
        return if (lead == reminderMinutes) null else LateReminder(lead)
    }
}

/** Les semaines d'un mois, du lundi au dimanche ; `null` pour les cases hors du mois. */
object MonthGrid {
    fun of(month: YearMonth): List<List<LocalDate?>> {
        val first = month.atDay(1)
        val start = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val end = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        return generateSequence(start) { it.plusDays(1) }
            .takeWhile { !it.isAfter(end) }
            .map { day -> day.takeIf { YearMonth.from(it) == month } }
            .chunked(7)
            .toList()
    }
}
