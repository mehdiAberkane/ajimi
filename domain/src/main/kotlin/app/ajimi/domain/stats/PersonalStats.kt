package app.ajimi.domain.stats

import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitDate
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** Une visite vue par les statistiques. */
data class StatVisit(
    val restaurantId: String,
    val restaurantName: String,
    val cuisine: String,
    val dateEpochDay: Long,
    val pricePaidCents: Long?,
    /** Id du membre → note de 1 à 10. */
    val scores: Map<String, Int>,
)

/** Le budget d'un mois : total payé et nombre de visites (dont celles avec un prix). */
data class MonthBudget(val month: YearMonth, val totalCents: Long, val visits: Int, val pricedVisits: Int)

data class CuisineCount(val cuisine: String, val visits: Int)

data class TopRestaurant(val restaurantId: String, val name: String, val average: Double, val visits: Int)

/** Un resto où vous n'êtes pas d'accord : ma moyenne, et celle des autres membres réunis. */
data class Disagreement(val restaurantId: String, val name: String, val mine: Double, val theirs: Double) {
    val gap: Double get() = abs(mine - theirs)
}

data class PersonalStats(
    val totalVisits: Int,
    val thisMonth: MonthBudget,
    val lastMonth: MonthBudget,
    val cuisines: List<CuisineCount>,
    val top: List<TopRestaurant>,
    /** Restos notés par moi et par au moins un autre membre. */
    val sharedRestaurants: Int,
    /** Écart moyen entre vos moyennes sur ces restos ; `null` s'il n'y en a pas. */
    val averageGap: Double?,
    val disagreements: List<Disagreement>,
) {
    val isEmpty: Boolean get() = totalVisits == 0
}

object PersonalStatsCalculator {
    const val TOP_SIZE = 10
    const val CUISINES_SIZE = 5
    const val DISAGREEMENTS_SIZE = 3

    /** Écart minimal pour parler de désaccord. */
    const val DISAGREEMENT_GAP = 2.0

    /**
     * @param me le membre de ce téléphone. Ses notes sont comparées à celles de tous les autres membres
     * réunis, qu'ils soient un ou quarante ; seul dans le carnet, pas de comparaison.
     * Les visites sans date (importées) comptent partout sauf dans le budget du mois.
     */
    fun compute(visits: List<StatVisit>, me: String?, today: LocalDate): PersonalStats {
        val month = YearMonth.from(today)
        val byRestaurant = visits.groupBy { it.restaurantId }

        val top = byRestaurant.values.mapNotNull { group ->
            val average = Score.average(group.flatMap { it.scores.values }) ?: return@mapNotNull null
            TopRestaurant(group.first().restaurantId, group.first().restaurantName, average, group.size)
        }.let { Ranking.byAverage(it, TopRestaurant::average, TopRestaurant::name) }.take(TOP_SIZE)

        val cuisines = visits.filter { it.cuisine.isNotBlank() }
            .groupBy { TextKey.of(it.cuisine) }.values
            .map { CuisineCount(it.first().cuisine, it.size) }
            .sortedWith(compareByDescending<CuisineCount> { it.visits }.thenBy { TextKey.of(it.cuisine) })
            .take(CUISINES_SIZE)

        val compared = if (me == null) emptyList() else byRestaurant.values.mapNotNull { group ->
            val mine = Score.average(group.mapNotNull { it.scores[me] }) ?: return@mapNotNull null
            val theirs = Score.average(group.flatMap { visit -> visit.scores.filterKeys { it != me }.values })
                ?: return@mapNotNull null
            Disagreement(group.first().restaurantId, group.first().restaurantName, mine, theirs)
        }

        return PersonalStats(
            totalVisits = visits.size,
            thisMonth = budget(visits, month),
            lastMonth = budget(visits, month.minusMonths(1)),
            cuisines = cuisines,
            top = top,
            sharedRestaurants = compared.size,
            averageGap = compared.takeIf { it.isNotEmpty() }?.map { it.gap }?.average(),
            disagreements = compared.filter { it.gap >= DISAGREEMENT_GAP }
                .sortedWith(compareByDescending<Disagreement> { it.gap }.thenBy { TextKey.of(it.name) })
                .take(DISAGREEMENTS_SIZE),
        )
    }

    private fun budget(visits: List<StatVisit>, month: YearMonth): MonthBudget {
        val inMonth = visits.filter {
            VisitDate.isKnown(it.dateEpochDay) && YearMonth.from(LocalDate.ofEpochDay(it.dateEpochDay)) == month
        }
        val priced = inMonth.mapNotNull { it.pricePaidCents }
        return MonthBudget(month, priced.sum(), inMonth.size, priced.size)
    }
}
