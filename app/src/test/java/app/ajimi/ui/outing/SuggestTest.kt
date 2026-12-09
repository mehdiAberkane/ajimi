package app.ajimi.ui.outing

import kotlin.test.Test
import kotlin.test.assertEquals

class SuggestTest {
    private val carnet = listOf(
        RestaurantChoice("1", "Atatakai"),
        RestaurantChoice("2", "Takara"),
        RestaurantChoice("3", "Crêperie Été"),
    )

    @Test
    fun `names starting with the text come first`() {
        assertEquals(listOf("Takara", "Atatakai"), suggest(carnet, "taka").map { it.name })
    }

    @Test
    fun `accents and case are ignored`() {
        assertEquals(listOf("3"), suggest(carnet, "CREPERIE ete").map { it.id })
    }

    @Test
    fun `nothing typed, nothing suggested`() {
        assertEquals(emptyList(), suggest(carnet, "  "))
    }
}
