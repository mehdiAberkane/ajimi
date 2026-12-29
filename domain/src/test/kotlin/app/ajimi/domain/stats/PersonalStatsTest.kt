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
            me = "me",
            today = today,
        )
        assertEquals(MonthBudget(YearMonth.of(2026, 12), 2500, 2, 1), stats.thisMonth)
        assertEquals(MonthBudget(YearMonth.of(2026, 11), 4000, 1, 1), stats.lastMonth)
    }

    @Test
    fun `the cost per person divides every bill by the people at the table`() {
        val visits = listOf(
            visit("a", price = 6000).copy(party = 2),
            visit("b", price = 10_000).copy(party = 6),
            visit("c", price = 9900),
            visit("d").copy(party = 4),
        )
        assertEquals(2000, PersonalStatsCalculator.compute(visits, "me", today).overview.averagePerPersonCents)
        assertNull(PersonalStatsCalculator.compute(visits.drop(2), "me", today).overview.averagePerPersonCents)
    }

    @Test
    fun `cuisines count restaurants of the notebook, tried or not, accents and case ignored`() {
        val stats = PersonalStatsCalculator.compute(
            listOf(visit("a", "Japonais"), visit("a", "Japonais"), visit("c", "Thaï")),
            me = "me",
            today = today,
            restaurants = listOf(
                StatRestaurant("a", "A", "Japonais"),
                StatRestaurant("b", "B", "japonais"),
                StatRestaurant("c", "C", "Thaï"),
                StatRestaurant("d", "D", ""),
            ),
        )
        assertEquals(listOf(CuisineCount("Japonais", 2, 1, 2), CuisineCount("Thaï", 1, 1, 1)), stats.cuisines)
    }

    @Test
    fun `the overview counts restaurants to try and tried, scores and spending`() {
        val stats = PersonalStatsCalculator.compute(
            listOf(
                visit("a", price = 3000, scores = mapOf("me" to 8, "you" to 6)),
                visit("a", price = 2000, scores = mapOf("me" to 10)),
                visit("e", scores = mapOf("you" to 6)),
            ),
            me = "me",
            today = today,
            restaurants = listOf(StatRestaurant("a", "A", ""), StatRestaurant("b", "B", ""), StatRestaurant("c", "C", "")),
        )
        val o = stats.overview
        // « e » a une visite mais manque à la liste : il compte quand même, comme testé.
        assertEquals(listOf(4, 2, 2, 3), listOf(o.restaurants, o.toTry, o.tried, o.visits))
        assertEquals(7.5, o.averageScore)
        assertEquals(9.0, o.myAverageScore)
        assertEquals(4, o.ratings)
        assertEquals(2500L, o.averageSpendCents)
        assertEquals(5000L, o.totalSpentCents)
        assertEquals(listOf(0, 0, 0, 0, 0, 2, 0, 1, 0, 1), stats.scoreSpread)
        assertEquals(listOf(Regular("a", "A", 2)), stats.regulars)
    }

    @Test
    fun `restaurants to try alone are not an empty notebook`() {
        val stats = PersonalStatsCalculator.compute(emptyList(), "me", today, listOf(StatRestaurant("a", "A", "")))
        assertTrue(!stats.isEmpty)
        assertNull(stats.overview.averageScore)
        assertNull(stats.overview.averageSpendCents)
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
            me = "me",
            today = today,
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
            me = "me",
            today = today,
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
            me = "me",
            today = today,
        )
        assertEquals(1, stats.sharedRestaurants)
        assertEquals(listOf(Disagreement("a", "A", 9.0, 5.0)), stats.disagreements)
    }
}
