package app.ajimi.domain.outing

import app.ajimi.domain.journal.FieldBounds
import java.time.LocalDateTime

/** La sortie que montre le widget « Prochaine sortie » (AJI-158), et quand il doit changer. */
object NextOuting {
    /** Une sortie reste affichée tant qu'on y est : pour l'itinéraire, ou prévenir d'un retard. */
    private const val LASTS_HOURS = 3L

    private fun start(dateEpochDay: Long, minuteOfDay: Int): LocalDateTime =
        FieldBounds.day(dateEpochDay).atTime(OutingTime.time(minuteOfDay))

    /** Finie trois heures après son début, et au plus tard à minuit. */
    fun isOver(dateEpochDay: Long, minuteOfDay: Int, now: LocalDateTime): Boolean {
        val start = start(dateEpochDay, minuteOfDay)
        return start.toLocalDate().isBefore(now.toLocalDate()) || !start.plusHours(LASTS_HOURS).isAfter(now)
    }

    /** Le prochain moment où l'affichage change sans que le carnet change : la fin de la sortie montrée, ou minuit (« Demain »). */
    fun nextChange(dateEpochDay: Long?, minuteOfDay: Int, now: LocalDateTime): LocalDateTime {
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay()
        val end = dateEpochDay?.let { start(it, minuteOfDay).plusHours(LASTS_HOURS) }
        return if (end != null && end.isAfter(now) && end.isBefore(midnight)) end else midnight
    }
}
