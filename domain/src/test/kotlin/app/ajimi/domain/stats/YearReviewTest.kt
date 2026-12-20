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
}
