package app.ajimi.domain.stats

import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitDate
import java.time.Month

/** Un plat noté : où et quand il a été mangé, et les notes reçues (tous membres). */
data class StatDish(val name: String, val restaurantName: String, val dateEpochDay: Long, val scores: List<Int>)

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

object YearReviewCalculator {
    const val TOP_SIZE = 5

    private fun year(visit: StatVisit): Int? = visit.dateEpochDay.takeIf(VisitDate::isKnown)?.let { FieldBounds.day(it).year }

    /** Les années qui ont au moins une visite datée, de la plus récente à la plus ancienne. */
    fun years(visits: List<StatVisit>): List<Int> = visits.mapNotNull(::year).distinct().sortedDescending()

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

        val months = inYear.groupBy { FieldBounds.day(it.dateEpochDay).month }
        val busiest = months.entries.sortedWith(compareByDescending<Map.Entry<Month, List<StatVisit>>> { it.value.size }.thenBy { it.key })
            .firstOrNull()

        val cuisine = inYear.filter { it.cuisine.isNotBlank() }.groupBy { TextKey.of(it.cuisine) }.values
            .sortedWith(compareByDescending<List<StatVisit>> { it.size }.thenBy { TextKey.of(it.first().cuisine) })
            .firstOrNull()?.first()?.cuisine

        val dish = dishes.filter { d -> VisitDate.isKnown(d.dateEpochDay) && FieldBounds.day(d.dateEpochDay).year == year }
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
