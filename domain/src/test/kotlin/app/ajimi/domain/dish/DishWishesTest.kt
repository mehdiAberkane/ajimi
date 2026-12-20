package app.ajimi.domain.dish

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class DishWishesTest {
    @Test
    fun `one wish per dish and per resto, accents and case aside`() {
        assertEquals(DishWishes.idFor("r1", "Gyōza"), DishWishes.idFor("r1", "GYOZA"))
        assertNotEquals(DishWishes.idFor("r1", "Gyoza"), DishWishes.idFor("r2", "Gyoza"))
        assertEquals("Ramen au miso", DishWishes.clean("  Ramen   au miso "))
        assertNull(DishWishes.clean("   "))
        assertNull(DishWishes.clean("x".repeat(DishForm.NAME_MAX + 1)))
    }
}
