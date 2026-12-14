package app.ajimi.domain.dish

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DishFormTest {

    @Test
    fun `a dish needs a short name`() {
        assertEquals(
            DishFields("Pad thaï", "Trop sucré"),
            assertIs<DishForm.Result.Valid>(DishForm.validate(" Pad  thaï", "Trop sucré ")).fields,
        )
        assertEquals(setOf(DishError.NAME_REQUIRED), assertIs<DishForm.Result.Invalid>(DishForm.validate(" ", "")).errors)
        assertEquals(setOf(DishError.TOO_LONG), assertIs<DishForm.Result.Invalid>(DishForm.validate("a", "x".repeat(201))).errors)
    }

    @Test
    fun `tasted dishes are grouped by name and ranked`() {
        val summary = TastedDishes.summarize(
            listOf(
                "Pad Thaï" to listOf(8, 6),
                "Curry" to listOf(9),
                "pad thai" to listOf(10),
                "Riz" to emptyList(),
            ),
        )
        assertEquals(listOf(TastedDish("Curry", 1, 9.0), TastedDish("Pad Thaï", 2, 8.0), TastedDish("Riz", 1, null)), summary)
    }

    @Test
    fun `recommended dishes are liked by both members, shared favourites first`() {
        val recommended = TastedDishes.recommend(
            listOf(
                "Curry" to mapOf("a" to 10),
                "Pad Thaï" to mapOf("a" to 8, "b" to 7),
                "pad thai" to mapOf("b" to 9),
                "Gyoza" to mapOf("a" to 10, "b" to 5),
                "Riz" to mapOf("a" to 6, "b" to 6),
                "Soupe" to emptyMap(),
            ),
        )
        assertEquals(listOf(RecommendedDish("Pad Thaï", 8.0, 2), RecommendedDish("Curry", 10.0, 1)), recommended)
    }

    @Test
    fun `at most three dishes are recommended`() {
        val many = (1..5).map { "Plat $it" to mapOf("a" to 8) }
        assertEquals(3, TastedDishes.recommend(many).size)
    }
}
