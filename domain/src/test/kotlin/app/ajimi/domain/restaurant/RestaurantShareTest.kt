package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RestaurantShareTest {
    private fun share(
        sourceUrl: String = "",
        latitude: Double? = null,
        longitude: Double? = null,
        address: String = "12 rue des Lilas, Lyon",
        dishes: List<String> = emptyList(),
        priceLevel: Int? = 2,
        average: Double? = 8.25,
    ) = RestaurantShare.of(
        name = " Chez Nico ", address = address, district = "Lyon 1er", cuisine = "Bistrot",
        priceLevel = priceLevel, sourceUrl = sourceUrl, latitude = latitude, longitude = longitude,
        average = average, dishes = dishes,
    )

    @Test
    fun `the details keep only what is known`() {
        val s = share(dishes = listOf("Tartare", " tartare", "Île flottante", "Quenelle", "Gratin"))
        assertEquals("Chez Nico", s.name)
        assertEquals("Bistrot · €€ · Lyon 1er", s.details)
        assertEquals("8,3", s.score)
        assertEquals(listOf("Tartare", "Île flottante", "Quenelle"), s.dishes)
        assertNull(share(average = null).score)
        assertEquals("Bistrot · Lyon 1er", share(priceLevel = null).details)
    }

    @Test
    fun `the link of the card wins, else the position, else the address`() {
        assertEquals("https://example.org/chez-nico", share(sourceUrl = "https://example.org/chez-nico").link)
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=45.76%2C4.83",
            share(sourceUrl = "geo:45.76,4.83", latitude = 45.76, longitude = 4.83).link,
        )
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=Chez%20Nico%2C%2012%20rue%20des%20Lilas%2C%20Lyon",
            share().link,
        )
        assertNull(share(address = "").link)
        assertNull(share(sourceUrl = "javascript:alert(1)", address = "").link)
    }

    @Test
    fun `received texts are cut to the form lengths`() {
        val share = RestaurantShare.of(
            "n".repeat(10_000), "a".repeat(10_000), "d".repeat(500), "c".repeat(500), 2, "", null, null, null,
            listOf("p".repeat(1000)),
        )
        assertEquals(RestaurantForm.NAME_MAX, share.name.length)
        assertEquals(RestaurantForm.ADDRESS_MAX, share.address.length)
        assertEquals(2 * RestaurantForm.SHORT_MAX + "€€".length + 2 * " · ".length, share.details.length)
        assertEquals(app.ajimi.domain.dish.DishForm.NAME_MAX, share.dishes.single().length)
    }
}
