package app.ajimi.ui.visit

import app.ajimi.domain.restaurant.RestaurantChoice
import kotlin.test.Test
import kotlin.test.assertEquals

class VisitPlacesTest {
    private val all = listOf(RestaurantChoice("z", "Zinc"), RestaurantChoice("e", "Été"), RestaurantChoice("b", "Bar"))

    private fun ids(today: List<String> = emptyList(), last: String? = null, query: String = "") =
        visitPlaces(all, today, last, query).map { it.choice.id to it.hint }

    @Test
    fun `today's outing, then the last opened, then the others by name`() {
        assertEquals(listOf("z" to PlaceHint.TODAY, "e" to PlaceHint.LAST_OPENED, "b" to null), ids(listOf("z"), "e"))
        assertEquals(listOf("b" to null, "e" to null, "z" to null), ids())
    }

    @Test
    fun `each place once, and none that has been deleted`() {
        assertEquals(listOf("z" to PlaceHint.TODAY, "b" to null, "e" to null), ids(listOf("z", "z", ""), "z"))
        assertEquals(listOf("b" to null, "e" to null, "z" to null), ids(listOf("parti"), "parti"))
    }

    @Test
    fun `a search looks at the names only`() {
        assertEquals(listOf("e" to null), ids(listOf("z"), "b", "ete"))
    }
}
