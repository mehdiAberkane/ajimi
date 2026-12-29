package app.ajimi.domain.notify

import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.visit.VisitDate
import java.time.LocalDate
import java.time.Period

/** Un resto du carnet, vu par le rappel « ça fait longtemps ». */
data class VisitedRestaurant(
    val id: String,
    val name: String,
    /** Moyenne sur 10 des notes des visites, tous membres confondus. */
    val average: Double?,
    val lastVisitDay: Long?,
    /** Ni fermé, ni en travaux, ni en congés aujourd'hui. */
    val available: Boolean = true,
)

/** « Ça fait 3 mois que vous n'êtes pas retournés chez X (9/10) ». */
data class LongTimeReminder(val id: String, val name: String, val average: Double, val months: Int)

/**
 * Choisit au plus un resto à rappeler : un resto qu'on a aimé et où on n'est pas retourné depuis longtemps.
 * Discret : un rappel par semaine au plus, et pas deux fois de suite le même resto en peu de temps.
 */
object LongTimeNoSee {
    /** Seuls les restos aimés : moyenne d'au moins 8/10. */
    const val MIN_AVERAGE = 8.0

    /** Pas de visite depuis au moins 3 mois. */
    const val MIN_MONTHS = 3

    /** Au plus un rappel par semaine, tous restos confondus. */
    const val GAP_DAYS = 7

    /** Le même resto n'est pas rappelé avant 3 mois. */
    const val SAME_AGAIN_DAYS = 90

    /**
     * @param planned les restos qui ont déjà une sortie prévue : inutile de les rappeler.
     * @param remindedOn jour du dernier rappel, par resto.
     * @param lastReminderDay jour du dernier rappel, tous restos confondus.
     * @return le mieux noté, puis celui qu'on n'a pas vu depuis le plus longtemps ; null s'il n'y a rien à dire.
     */
    fun pick(
        restaurants: List<VisitedRestaurant>,
        today: LocalDate,
        planned: Set<String> = emptySet(),
        remindedOn: Map<String, Long> = emptyMap(),
        lastReminderDay: Long? = null,
    ): LongTimeReminder? {
        val day = today.toEpochDay()
        if (lastReminderDay != null && day - lastReminderDay < GAP_DAYS) return null
        return restaurants.asSequence()
            .filter { it.available && it.name.isNotBlank() && it.id !in planned }
            .filter { (it.average ?: 0.0) >= MIN_AVERAGE }
            .filter { r -> remindedOn[r.id]?.let { day - it >= SAME_AGAIN_DAYS } ?: true }
            .mapNotNull { r ->
                val last = r.lastVisitDay?.takeIf(VisitDate::isKnown)?.let(FieldBounds::day) ?: return@mapNotNull null
                val months = Period.between(last, today).toTotalMonths().toInt()
                if (months < MIN_MONTHS) null else LongTimeReminder(r.id, r.name.trim(), r.average!!, months) to last
            }
            .sortedWith(compareByDescending<Pair<LongTimeReminder, LocalDate>> { it.first.average }.thenBy { it.second })
            .firstOrNull()?.first
    }
}
