package app.ajimi.domain.stats

import java.time.LocalDate
import java.time.Month
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YearReviewTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    private fun visit(restaurant: String, date: Long, cuisine: String = "", price: Long? = null, vararg scores: Int) =
        StatVisit(restaurant, restaurant.uppercase(), cuisine, date, price, scores.withIndex().associate { "m${it.index}" to it.value })

    private val visits = listOf(
        visit("lu", day(2025, 6, 1), "Japonais", 3000, 8),
        visit("lu", day(2026, 3, 2), "Japonais", 3500, 9, 9),
        visit("ko", day(2026, 3, 20), "japonais", 2000, 6),
        visit("za", day(2026, 7, 14), "Italien", null, 7),
        visit("bo", day(2026, 3, 28), "Thaï", 4500),
        visit("im", 0, "Coréen", 9900, 10),
    )

    @Test
    fun `the years with a dated visit, most recent first`() {
        assertEquals(listOf(2026, 2025), YearReviewCalculator.years(visits))
    }

    @Test
    fun `a year counts its visits, its restaurants and the ones discovered that year`() {
        val review = YearReviewCalculator.compute(2026, visits)!!
        assertEquals(4, review.visits)
        assertEquals(4, review.restaurants)
        assertEquals(3, review.discoveries, "Lu était déjà connu en 2025")
        assertEquals(Month.MARCH to 3, review.busiestMonth to review.busiestMonthVisits)
        assertEquals("Japonais", review.topCuisine, "accents et casse ignorés")
        assertEquals(listOf("LU", "ZA", "KO"), review.top.map { it.name }, "le resto sans note n'est pas classé")
        assertEquals(10_000L to 3, review.totalSpentCents to review.pricedVisits)
        assertEquals(3333L, review.averageSpendCents)
    }

    @Test
    fun `undated visits stay out, and a year without visits has no review`() {
        assertNull(YearReviewCalculator.compute(2024, visits))
        assertEquals(1, YearReviewCalculator.compute(2025, visits)!!.visits)
    }

    @Test
    fun `five years face each other, the empty one included and the undated visits aside`() {
        val more = visits + listOf(
            visit("lu", day(2028, 1, 1), "Japonais", 1000, 5),
            visit("im", day(2028, 12, 31), "Coréen", null, 6),
            visit("ne", day(2029, 5, 5)),
        )
        val comparison = YearReviewCalculator.compare(more)
        assertEquals(1, comparison.undated)
        assertEquals(listOf(2029, 2028, 2027, 2026, 2025), comparison.lines.map { it.year })
        val (y29, y28, y27, y26, y25) = comparison.lines
        assertEquals(YearLine(2029, 1, 1, 1, 0, 0, null), y29)
        assertNull(y29.averageSpendCents)
        assertEquals(YearLine(2028, 2, 2, 0, 1000, 1, 5.5), y28, "« im » était déjà connu, sans date")
        assertEquals(YearLine(2027, 0, 0, 0, 0, 0, null), y27)
        assertEquals(YearLine(2025, 1, 1, 1, 3000, 1, 8.0), y25)
        // Les mêmes chiffres que le bilan de l'année.
        val review = YearReviewCalculator.compute(2026, more)!!
        assertEquals(
            listOf<Any?>(review.visits, review.restaurants, review.discoveries, review.totalSpentCents, review.averageSpendCents),
            listOf<Any?>(y26.visits, y26.restaurants, y26.discoveries, y26.totalSpentCents, y26.averageSpendCents),
        )
        assertEquals(7.75, y26.averageScore)
    }

    @Test
    fun `nothing to compare without a dated visit`() {
        assertEquals(YearComparison(undated = 1), YearReviewCalculator.compare(listOf(visit("im", 0))))
        assertEquals(1, YearReviewCalculator.compare(visits.take(1)).lines.size)
    }

    @Test
    fun `the dish of the year is the best rated one eaten that year`() {
        val dishes = listOf(
            StatDish("Ramen", "LU", day(2026, 3, 2), listOf(9, 10)),
            StatDish("Gyoza", "LU", day(2026, 3, 2), listOf(10)),
            StatDish("Tiramisu", "ZA", day(2025, 7, 14), listOf(10, 10)),
            StatDish("Pad thaï", "BO", day(2026, 3, 28), emptyList()),
        )
        assertEquals(YearDish("Gyoza", "LU", 10.0, 1), YearReviewCalculator.compute(2026, visits, dishes)!!.dish)
        assertNull(YearReviewCalculator.compute(2026, visits)!!.dish)
    }

    /** AJI-175 */
    @Test
    fun `a visit with only its year counts in that year, in no month`() {
        val yearOnly = visit("yo", 0, "Coréen", 1000, 10).copy(year = 2024)
        val all = visits + yearOnly
        assertEquals(listOf(2026, 2025, 2024), YearReviewCalculator.years(all))
        val review = YearReviewCalculator.compute(2024, all, listOf(StatDish("Bibimbap", "YO", 0, listOf(9), 2024)))!!
        assertEquals(listOf(1, 1, 1), listOf(review.visits, review.restaurants, review.discoveries))
        assertEquals(1000L to "Bibimbap", review.totalSpentCents to review.dish?.name)
        assertNull(review.busiestMonth)
        val comparison = YearReviewCalculator.compare(all)
        assertEquals(1, comparison.undated)
        assertEquals(1, comparison.lines.last { it.year == 2024 }.visits)
        assertEquals(4, YearReviewCalculator.compute(2026, all)!!.visits)

        val stats = PersonalStatsCalculator.compute(listOf(yearOnly.copy(year = 2026)), null, LocalDate.of(2026, 1, 15))
        assertEquals(1, stats.totalVisits)
        assertEquals(0 to 0L, stats.thisMonth.visits to stats.thisMonth.totalCents)
    }
}
