package app.ajimi.domain.dish

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DishFormTest {

    @Test
    fun `a dish needs a short name`() {
        assertEquals(DishFields("Pad thaï", "Trop sucré"), assertIs<DishForm.Result.Valid>(DishForm.validate(" Pad  thaï", "Trop sucré ")).fields)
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
}
