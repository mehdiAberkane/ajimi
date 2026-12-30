package app.ajimi.domain.stats

import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitDate
import java.time.Month

/** Un plat noté : où et quand il a été mangé, et les notes reçues (tous membres). */
data class StatDish(val name: String, val restaurantName: String, val dateEpochDay: Long, val scores: List<Int>, val year: Int? = null)

/** Le plat de l'année : le mieux noté, avec sa moyenne et le nombre de notes. */
data class YearDish(val name: String, val restaurantName: String, val average: Double, val ratings: Int)

/** « Notre année » (AJI-101) : le bilan d'une année du carnet, à partager. */
data class YearReview(
    val year: Int,
    val visits: Int,
    /** Restos différents visités dans l'année. */
    val restaurants: Int,
    /** Dont ceux visités pour la première fois cette année-là. */
    val discoveries: Int,
    val top: List<TopRestaurant>,
    val totalSpentCents: Long,
    val pricedVisits: Int,
    /** Le mois où vous êtes le plus sortis, et combien de fois ; `null` sans visite. */
    val busiestMonth: Month?,
    val busiestMonthVisits: Int,
    /** La cuisine la plus visitée ; `null` si aucune visite n'a de cuisine. */
    val topCuisine: String?,
    val dish: YearDish?,
) {
    val averageSpendCents: Long? get() = if (pricedVisits == 0) null else Math.round(totalSpentCents.toDouble() / pricedVisits)
}

/** Une année face aux autres (AJI-167). */
data class YearLine(
    val year: Int,
    val visits: Int,
    val restaurants: Int,
    val discoveries: Int,
    val totalSpentCents: Long,
    val pricedVisits: Int,
    /** Moyenne des notes de visite de l'année, tous membres ; `null` sans note. */
    val averageScore: Double?,
) {
    val averageSpendCents: Long? get() = if (pricedVisits == 0) null else Math.round(totalSpentCents.toDouble() / pricedVisits)
}

/**
 * @param lines de la plus récente à la plus ancienne, sans trou : une année sans visite y est, à zéro.
 * @param undated les visites sans date, dans aucune année.
 */
data class YearComparison(val lines: List<YearLine> = emptyList(), val undated: Int = 0)

object YearReviewCalculator {
    const val TOP_SIZE = 5

    private fun year(visit: StatVisit): Int? = VisitDate.year(visit.dateEpochDay, visit.year)

    /** Les années qui ont au moins une visite, au jour ou à l'année près, de la plus récente à la plus ancienne. */
    fun years(visits: List<StatVisit>): List<Int> = visits.mapNotNull(::year).distinct().sortedDescending()

    /** Toutes les années, de la première visite datée à la dernière. */
    fun compare(visits: List<StatVisit>): YearComparison {
        val byYear = visits.groupBy(::year)
        val undated = byYear[null].orEmpty()
        val known = byYear.keys.filterNotNull()
        if (known.isEmpty()) return YearComparison(undated = undated.size)
        val seen = undated.mapTo(HashSet()) { it.restaurantId }
        val lines = (known.min()..known.max()).map { year ->
            val inYear = byYear[year].orEmpty()
            val places = inYear.mapTo(HashSet()) { it.restaurantId }
            val priced = inYear.mapNotNull { it.pricePaidCents }
            YearLine(
                year = year,
                visits = inYear.size,
                restaurants = places.size,
                discoveries = places.count(seen::add),
                totalSpentCents = priced.sum(),
                pricedVisits = priced.size,
                averageScore = Score.average(inYear.flatMap { it.scores.values }),
            )
        }
        return YearComparison(lines.reversed(), undated.size)
    }

    /**
     * Le bilan de [year]. Les visites sans date (importées) n'y entrent pas : on ne sait pas de quelle année elles sont.
     * @return `null` si l'année n'a aucune visite datée.
     */
    fun compute(year: Int, visits: List<StatVisit>, dishes: List<StatDish> = emptyList()): YearReview? {
        val inYear = visits.filter { year(it) == year }
        if (inYear.isEmpty()) return null
        val byRestaurant = inYear.groupBy { it.restaurantId }
        // Déjà visité une année d'avant, ou avant sans date connue : pas une découverte.
        val knownBefore = visits.filter { v -> year(v).let { it == null || it < year } }.map { it.restaurantId }.toSet()

        val top = byRestaurant.values.mapNotNull { group ->
            val average = Score.average(group.flatMap { it.scores.values }) ?: return@mapNotNull null
            TopRestaurant(group.first().restaurantId, group.first().restaurantName, average, group.size)
        }.let { Ranking.byAverage(it, TopRestaurant::average, TopRestaurant::name) }.take(TOP_SIZE)

        // Une année seule ne dit pas le mois.
        val months = inYear.filter { VisitDate.isKnown(it.dateEpochDay) }.groupBy { FieldBounds.day(it.dateEpochDay).month }
        val busiest = months.entries.sortedWith(compareByDescending<Map.Entry<Month, List<StatVisit>>> { it.value.size }.thenBy { it.key })
            .firstOrNull()

        val cuisine = inYear.filter { it.cuisine.isNotBlank() }.groupBy { TextKey.of(it.cuisine) }.values
            .sortedWith(compareByDescending<List<StatVisit>> { it.size }.thenBy { TextKey.of(it.first().cuisine) })
            .firstOrNull()?.first()?.cuisine

        val dish = dishes.filter { d -> VisitDate.year(d.dateEpochDay, d.year) == year }
            .mapNotNull { d -> Score.average(d.scores)?.let { YearDish(d.name, d.restaurantName, it, d.scores.size) } }
            .sortedWith(
                compareByDescending<YearDish> { it.average }.thenByDescending { it.ratings }.thenBy { TextKey.of(it.name) },
            )
            .firstOrNull()

        val priced = inYear.mapNotNull { it.pricePaidCents }
        return YearReview(
            year = year,
            visits = inYear.size,
            restaurants = byRestaurant.size,
            discoveries = byRestaurant.keys.count { it !in knownBefore },
            top = top,
            totalSpentCents = priced.sum(),
            pricedVisits = priced.size,
            busiestMonth = busiest?.key,
            busiestMonthVisits = busiest?.value?.size ?: 0,
            topCuisine = cuisine,
            dish = dish,
        )
    }
}
