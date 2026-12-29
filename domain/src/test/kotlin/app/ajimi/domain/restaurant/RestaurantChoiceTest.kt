package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals

class RestaurantChoiceTest {
    private val carnet = listOf(
        RestaurantChoice("1", "Atatakai"),
        RestaurantChoice("2", "Takara"),
        RestaurantChoice("3", "Crêperie Été"),
    )

    @Test
    fun `names starting with the text come first`() {
        assertEquals(listOf("Takara", "Atatakai"), RestaurantChoice.suggest(carnet, "taka").map { it.name })
    }

    @Test
    fun `accents and case are ignored`() {
        assertEquals(listOf("3"), RestaurantChoice.suggest(carnet, "CREPERIE ete").map { it.id })
    }

    @Test
    fun `nothing typed, nothing suggested`() {
        assertEquals(emptyList(), RestaurantChoice.suggest(carnet, "  "))
    }
}
