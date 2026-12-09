package app.ajimi.domain.stats

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PersonalStatsTest {

    private val today = LocalDate.of(2026, 12, 8)
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    private fun visit(
        restaurant: String,
        cuisine: String = "",
        date: Long = 0,
        price: Long? = null,
        scores: Map<String, Int> = emptyMap(),
    ) = StatVisit(restaurant, restaurant.uppercase(), cuisine, date, price, scores)

    @Test
    fun `the month budget sums the prices of dated visits`() {
        val stats = PersonalStatsCalculator.compute(
            listOf(
                visit("a", date = day(2026, 12, 1), price = 2500),
                visit("b", date = day(2026, 12, 5)),
                visit("c", date = day(2026, 11, 30), price = 4000),
                visit("d", date = 0, price = 9900),
            ),
            me = "me", today = today,
        )
        assertEquals(MonthBudget(YearMonth.of(2026, 12), 2500, 2, 1), stats.thisMonth)
        assertEquals(MonthBudget(YearMonth.of(2026, 11), 4000, 1, 1), stats.lastMonth)
    }

    @Test
    fun `cuisines are counted by visit, accents and case ignored`() {
        val stats = PersonalStatsCalculator.compute(
            listOf(visit("a", "Japonais"), visit("b", "japonais"), visit("c", "Thaï"), visit("d", "")),
            me = "me", today = today,
        )
        assertEquals(listOf(CuisineCount("Japonais", 2), CuisineCount("Thaï", 1)), stats.cuisines)
    }

    @Test
    fun `the top ranks restaurants by average over all visits`() {
        val stats = PersonalStatsCalculator.compute(
            listOf(
                visit("a", scores = mapOf("me" to 6)),
                visit("a", scores = mapOf("me" to 10)),
                visit("b", scores = mapOf("me" to 9)),
                visit("c"),
            ),
            me = "me", today = today,
        )
        assertEquals(listOf("b" to 9.0, "a" to 8.0), stats.top.map { it.restaurantId to it.average })
        assertEquals(2, stats.top[1].visits)
    }

    @Test
    fun `gaps compare my average with the other members' on restaurants we both rated`() {
        val stats = PersonalStatsCalculator.compute(
            listOf(
                visit("a", scores = mapOf("me" to 9, "you" to 4)),
                visit("b", scores = mapOf("me" to 7, "you" to 8)),
                visit("c", scores = mapOf("me" to 7)),
            ),
            me = "me", today = today,
        )
        assertEquals(2, stats.sharedRestaurants)
        assertEquals(3.0, stats.averageGap)
        assertEquals(listOf(Disagreement("a", "A", 9.0, 4.0)), stats.disagreements)
    }

    @Test
    fun `alone, there is no comparison`() {
        val stats = PersonalStatsCalculator.compute(listOf(visit("a", scores = mapOf("me" to 9))), "me", today)
        assertNull(stats.averageGap)
        assertTrue(stats.disagreements.isEmpty())
        assertTrue(PersonalStatsCalculator.compute(emptyList(), "me", today).isEmpty)
        // Des visites importées, sans date ni note : ce n'est pas un carnet vide.
        assertTrue(!PersonalStatsCalculator.compute(listOf(visit("a")), "me", today).isEmpty)
    }

    @Test
    fun `in a group, my scores are compared with everyone else's together`() {
        val stats = PersonalStatsCalculator.compute(
            listOf(
                visit("a", scores = mapOf("me" to 9, "you" to 4, "them" to 6)),
                visit("b", scores = mapOf("you" to 8, "them" to 2)),
            ),
            me = "me", today = today,
        )
        assertEquals(1, stats.sharedRestaurants)
        assertEquals(listOf(Disagreement("a", "A", 9.0, 5.0)), stats.disagreements)
    }
}
