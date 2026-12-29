package app.ajimi.ui.restaurant

import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.domain.restaurant.RestaurantFilter
import app.ajimi.domain.restaurant.RestaurantSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TabViewTest {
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

    @Test
    fun `a filtered tab is sorted, counts all its restaurants, and still offers every value`() {
        val tab = tabView(items, RestaurantFilter().toggle(FilterField.CUISINE, "japonais"), RestaurantSort.OLDEST)
        assertEquals(listOf("Bo", "Lu"), tab.items.map { it.restaurant.id })
        assertEquals(4, tab.total)
        assertEquals(listOf("", "japonais", "thai"), tab.options.getValue(FilterField.CUISINE).map { it.key })
        assertFalse(FilterField.RECOMMENDED_BY !in tab.options)
    }
}
