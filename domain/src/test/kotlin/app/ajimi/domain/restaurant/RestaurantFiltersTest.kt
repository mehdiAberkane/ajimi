package app.ajimi.domain.restaurant

import app.ajimi.domain.lists.ThemeListMembership
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RestaurantFiltersTest {
    private data class Resto(
        override val id: String,
        override val cuisine: String = "",
        override val district: String = "",
        override val priceLevel: Int? = null,
        override val tags: List<String> = emptyList(),
        override val recommendedBy: String = "",
        override val createdAt: Long = 0,
        override val averageScore: Double? = null,
        override val name: String = id,
    ) : ListedRestaurant

    private val items = listOf(
        Resto("Lu", cuisine = "Japonais", district = "Marais", priceLevel = 2, tags = listOf("terrasse"), createdAt = 3),
        Resto("Bo", cuisine = "japonais", district = "Bastille", priceLevel = 1, createdAt = 1, recommendedBy = "Aki"),
        Resto("Ki", cuisine = "Thaï", district = "marais", priceLevel = 3, tags = listOf("Terrasse", "végé"), createdAt = 2),
        Resto("Za", createdAt = 4),
    )

    private fun RestaurantFilter.ids() = items.filter { matches(it) }.map { it.id }

    @Test
    fun `a cuisine filter keeps only that type, whatever the accents or case`() {
        val japanese = RestaurantFilter().toggle(FilterField.CUISINE, "japonais")
        assertEquals(listOf("Lu", "Bo"), japanese.ids())
        assertEquals(listOf("Za"), RestaurantFilter().toggle(FilterField.CUISINE, "").ids())
        assertEquals(listOf("Lu", "Bo", "Za"), japanese.toggle(FilterField.CUISINE, "").ids())
    }

    @Test
    fun `filters add up across fields, and are undone one by one or all at once`() {
        val filter = RestaurantFilter().toggle(FilterField.DISTRICT, "marais").toggle(FilterField.TAG, "terrasse")
        assertTrue(filter.active)
        assertEquals(listOf("Lu", "Ki"), filter.ids())
        assertEquals(listOf("Ki"), filter.toggle(FilterField.PRICE, "3").ids())
        assertEquals(listOf("Ki"), filter.toggle(FilterField.TAG, "vege").toggle(FilterField.TAG, "terrasse").ids())
        assertEquals(listOf("Lu", "Ki"), filter.clear(FilterField.TAG).ids())
        assertFalse(filter.toggle(FilterField.DISTRICT, "marais").clear(FilterField.TAG).active)
        assertEquals(listOf("Bo"), RestaurantFilter().toggle(FilterField.RECOMMENDED_BY, "aki").ids())
    }

    @Test
    fun `only the values found in the notebook are offered, with their usual spelling and count`() {
        assertEquals(
            listOf(FilterValue("", "", 1), FilterValue("japonais", "Japonais", 2), FilterValue("thai", "Thaï", 1)),
            RestaurantFilter.options(items, FilterField.CUISINE),
        )
        assertEquals(listOf("", "1", "2", "3"), RestaurantFilter.options(items, FilterField.PRICE).map { it.key })
        assertEquals(listOf("", "terrasse", "vege"), RestaurantFilter.options(items, FilterField.TAG).map { it.key })
        assertEquals(2, RestaurantFilter.options(items, FilterField.TAG).single { it.key == "terrasse" }.count)
        assertEquals(
            emptyList(),
            RestaurantFilter.options(
                items.filter {
                    it.recommendedBy.isEmpty()
                },
                FilterField.RECOMMENDED_BY,
            ),
        )
    }

    @Test
    fun `restaurants are sorted by date added, name or score`() {
        val scored = items + Resto("Mo", averageScore = 8.0, createdAt = 0) + Resto("Ne", averageScore = 9.0, createdAt = 0)
        assertEquals(listOf("Za", "Lu", "Ki", "Bo", "Mo", "Ne"), sortRestaurants(scored, RestaurantSort.NEWEST).map { it.id })
        assertEquals(listOf("Mo", "Ne", "Bo", "Ki", "Lu", "Za"), sortRestaurants(scored, RestaurantSort.OLDEST).map { it.id })
        assertEquals(listOf("Bo", "Ki", "Lu", "Mo", "Ne", "Za"), sortRestaurants(scored, RestaurantSort.NAME).map { it.id })
        assertEquals(listOf("Ne", "Mo"), sortRestaurants(scored, RestaurantSort.SCORE).take(2).map { it.id })
    }

    @Test
    fun `an accent does not change the place of a name, in either sort`() {
        val tied = listOf("Zinc", "Épicure", "Fuji").map { Resto(it, averageScore = 8.0) }
        assertEquals(listOf("Épicure", "Fuji", "Zinc"), sortRestaurants(tied, RestaurantSort.SCORE).map { it.id })
        assertEquals(listOf("Épicure", "Fuji", "Zinc"), sortRestaurants(tied, RestaurantSort.NAME).map { it.id })
    }

    @Test
    fun `the saved sort is read back, and each tab keeps its former order by default`() {
        assertEquals(RestaurantSort.OLDEST, RestaurantSort.of("oldest", tried = true))
        assertEquals(RestaurantSort.NEWEST, RestaurantSort.of(null, tried = false))
        assertEquals(RestaurantSort.NEWEST, RestaurantSort.of(null, tried = null))
        assertEquals(RestaurantSort.SCORE, RestaurantSort.of("inconnu", tried = true))
    }

    @Test
    fun `a list filter keeps the restaurants of the chosen lists, and survives a rename`() {
        val lists = mapOf(
            "Lu" to listOf(ThemeListMembership("Lu", "list:tokyo", "Tokyo"), ThemeListMembership("Lu", "list:anniv", "Anniversaires")),
            "Ki" to listOf(ThemeListMembership("Ki", "list:tokyo", "Tokyo 2027")),
        )
        val tokyo = RestaurantFilter().toggle(FilterField.LIST, "list:tokyo")
        assertEquals(listOf("Lu", "Ki"), items.filter { tokyo.matches(it, lists) }.map { it.id })
        val unlisted = RestaurantFilter().toggle(FilterField.LIST, "")
        assertEquals(listOf("Bo", "Za"), items.filter { unlisted.matches(it, lists) }.map { it.id })

        val options = RestaurantFilter.options(items, FilterField.LIST, lists)
        assertEquals(listOf("" to 2, "list:anniv" to 1, "list:tokyo" to 2), options.map { it.key to it.count })
        assertEquals("Anniversaires", options[1].label)
        assertTrue(RestaurantFilter.options(items, FilterField.LIST).isEmpty(), "aucune liste : pas de filtre proposé")
    }
}
