package app.ajimi.domain.notify

import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.visit.VisitDate
import java.time.LocalDate

/** Une visite datée, vue par le rappel « il y a un an ». */
data class PastVisit(val restaurantId: String, val restaurantName: String, val epochDay: Long, val average: Double?)

/** « Il y a un an, vous étiez chez X. » */
data class YearsAgoReminder(val restaurantId: String, val name: String, val years: Int)

object YearsAgo {
    /** Un mauvais souvenir ne se rappelle pas : sous 5/10, rien. Une visite sans note compte. */
    const val MIN_AVERAGE = 5.0

    /**
     * La visite faite ce même jour, une ou plusieurs années plus tôt : la plus récente, puis la mieux notée.
     * Une visite du 29 février se rappelle le 28 les années qui n'en ont pas.
     */
    fun pick(visits: List<PastVisit>, today: LocalDate): YearsAgoReminder? = visits
        .filter { VisitDate.isKnown(it.epochDay) && it.restaurantName.isNotBlank() && (it.average ?: MIN_AVERAGE) >= MIN_AVERAGE }
        .mapNotNull { visit ->
            val day = FieldBounds.day(visit.epochDay)
            val years = today.year - day.year
            if (years >= 1 && day.plusYears(years.toLong()) == today) visit to years else null
        }
        .sortedWith(compareBy<Pair<PastVisit, Int>> { it.second }.thenByDescending { it.first.average ?: 0.0 })
        .firstOrNull()
        ?.let { (visit, years) -> YearsAgoReminder(visit.restaurantId, visit.restaurantName.trim(), years) }
}
