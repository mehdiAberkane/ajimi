package app.ajimi.ui.restaurant

import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.local.ThemeListMembership
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RestaurantFiltersTest {
    private fun resto(
        id: String,
        cuisine: String = "",
        district: String = "",
        price: Int? = null,
        tags: List<String> = emptyList(),
        by: String = "",
        createdAt: Long = 0,
        average: Double? = null,
    ) = RestaurantSummary(
        RestaurantEntity(
            id,
            name = id,
            cuisine = cuisine,
            district = district,
            priceLevel = price,
            tags = tags,
            recommendedBy = by,
            createdAt = createdAt,
        ),
        if (average != null) 1 else 0,
        average,
        null,
    )

    private val items = listOf(
        resto("Lu", cuisine = "Japonais", district = "Marais", price = 2, tags = listOf("terrasse"), createdAt = 3),
        resto("Bo", cuisine = "japonais", district = "Bastille", price = 1, createdAt = 1, by = "Aki"),
        resto("Ki", cuisine = "Thaï", district = "marais", price = 3, tags = listOf("Terrasse", "végé"), createdAt = 2),
        resto("Za", createdAt = 4),
    )

    private fun RestaurantFilter.ids() = items.filter { matches(it.restaurant) }.map { it.restaurant.id }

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
                    it.restaurant.recommendedBy.isEmpty()
                },
                FilterField.RECOMMENDED_BY,
            ),
        )
    }

    @Test
    fun `restaurants are sorted by date added, name or score`() {
        val scored = items + resto("Mo", average = 8.0, createdAt = 0) + resto("Ne", average = 9.0, createdAt = 0)
        assertEquals(listOf("Za", "Lu", "Ki", "Bo", "Mo", "Ne"), sortRestaurants(scored, RestaurantSort.NEWEST).map { it.restaurant.id })
        assertEquals(listOf("Mo", "Ne", "Bo", "Ki", "Lu", "Za"), sortRestaurants(scored, RestaurantSort.OLDEST).map { it.restaurant.id })
        assertEquals(listOf("Bo", "Ki", "Lu", "Mo", "Ne", "Za"), sortRestaurants(scored, RestaurantSort.NAME).map { it.restaurant.id })
        assertEquals(listOf("Ne", "Mo"), sortRestaurants(scored, RestaurantSort.SCORE).take(2).map { it.restaurant.id })
    }

    @Test
    fun `the saved sort is read back, and each tab keeps its former order by default`() {
        assertEquals(RestaurantSort.OLDEST, RestaurantSort.of("oldest", tried = true))
        assertEquals(RestaurantSort.NEWEST, RestaurantSort.of(null, tried = false))
        assertEquals(RestaurantSort.SCORE, RestaurantSort.of("inconnu", tried = true))
    }

    @Test
    fun `a filtered tab is sorted, counts all its restaurants, and still offers every value`() {
        val tab = tabView(items, RestaurantFilter().toggle(FilterField.CUISINE, "japonais"), RestaurantSort.OLDEST)
        assertEquals(listOf("Bo", "Lu"), tab.items.map { it.restaurant.id })
        assertEquals(4, tab.total)
        assertEquals(listOf("", "japonais", "thai"), tab.options.getValue(FilterField.CUISINE).map { it.key })
        assertFalse(FilterField.RECOMMENDED_BY !in tab.options)
    }

    @Test
    fun `a list filter keeps the restaurants of the chosen lists, and survives a rename`() {
        val lists = mapOf(
            "Lu" to listOf(ThemeListMembership("Lu", "list:tokyo", "Tokyo"), ThemeListMembership("Lu", "list:anniv", "Anniversaires")),
            "Ki" to listOf(ThemeListMembership("Ki", "list:tokyo", "Tokyo 2027")),
        )
        val tokyo = RestaurantFilter().toggle(FilterField.LIST, "list:tokyo")
        assertEquals(listOf("Lu", "Ki"), items.filter { tokyo.matches(it.restaurant, lists) }.map { it.restaurant.id })
        val unlisted = RestaurantFilter().toggle(FilterField.LIST, "")
        assertEquals(listOf("Bo", "Za"), items.filter { unlisted.matches(it.restaurant, lists) }.map { it.restaurant.id })

        val options = RestaurantFilter.options(items, FilterField.LIST, lists)
        assertEquals(listOf("" to 2, "list:anniv" to 1, "list:tokyo" to 2), options.map { it.key to it.count })
        assertEquals("Anniversaires", options[1].label)
        assertTrue(RestaurantFilter.options(items, FilterField.LIST).isEmpty(), "aucune liste : pas de filtre proposé")
    }
}
