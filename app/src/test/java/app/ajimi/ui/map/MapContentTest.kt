package app.ajimi.ui.map

import app.ajimi.data.RestaurantLists
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.lists.ThemeListMembership
import app.ajimi.domain.map.Bounds
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.domain.restaurant.RestaurantFilter
import org.maplibre.android.geometry.LatLngBounds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MapContentTest {
    private fun resto(id: String, cuisine: String = "", at: Pair<Double, Double>? = 48.85 to 2.35, visits: Int = 0) = RestaurantSummary(
        RestaurantEntity(id, name = id, cuisine = cuisine, latitude = at?.first, longitude = at?.second),
        visits,
        if (visits > 0) 8.0 else null,
        null,
    )

    private val lists = RestaurantLists(
        toTry = listOf(resto("Lu", "Japonais"), resto("Za", "Italien"), resto("Ko", "japonais", at = null)),
        tried = listOf(resto("Bo", "Japonais", visits = 1), resto("Ki", "Thaï", visits = 2)),
    )

    private fun MapContent.ids() = pins.pins.map { it.id }.toSet()

    @Test
    fun `without filters, every resto with a position is on the map`() {
        val all = mapContent(lists, MapFilter(), null)
        assertEquals(setOf("Lu", "Za", "Bo", "Ki"), all.ids())
        assertEquals(5 to 5, all.shown to all.total)
        assertEquals(1, all.pins.withoutPosition)
        assertFalse(all.filter.active)
        assertTrue(all.anyPin)
    }

    @Test
    fun `an imported resto with only its Maps link is on the map, as approximate`() {
        val link = "https://www.google.com/maps/place/X/data=!4m2!3m1!1s0x47e66e2964e34e2d:0x8ddca9ee380ef7e0"
        val imported = RestaurantSummary(RestaurantEntity("Im", name = "Im", sourceUrl = link), 0, null, null)
        val view = mapContent(RestaurantLists(toTry = listOf(imported, resto("Ko", at = null)), tried = emptyList()), MapFilter(), null)
        assertEquals(listOf("Im"), view.pins.pins.map { it.id })
        assertTrue(view.pins.pins.single().approximate)
        assertEquals(1, view.pins.withoutPosition)
        assertTrue(view.anyPin, "la carte s'ouvre même si seuls des liens donnent une position")
    }

    @Test
    fun `a cuisine keeps only its pins, and counts those off the map too`() {
        val japanese = mapContent(lists, MapFilter(fields = RestaurantFilter().toggle(FilterField.CUISINE, "japonais")), null)
        assertEquals(setOf("Lu", "Bo"), japanese.ids())
        assertEquals(3 to 5, japanese.shown to japanese.total)
        assertTrue(japanese.filter.active)
    }

    @Test
    fun `to try or tried keeps one list, and offers only its values`() {
        val tried = mapContent(lists, MapFilter(tried = true), null)
        assertEquals(setOf("Bo", "Ki"), tried.ids())
        assertEquals(listOf("japonais", "thai"), tried.options.getValue(FilterField.CUISINE).map { it.key })
        assertEquals(setOf("Lu", "Za"), mapContent(lists, MapFilter(tried = false), null).ids())
    }

    @Test
    fun `a search keeps only what it found, together with the filters`() {
        assertEquals(setOf("Lu", "Ki"), mapContent(lists, MapFilter(), setOf("Lu", "Ki", "Ko")).ids())
        assertEquals(setOf("Ki"), mapContent(lists, MapFilter(tried = true), setOf("Lu", "Ki")).ids())
        assertEquals(0, mapContent(lists, MapFilter(), emptySet()).shown)
    }

    @Test
    fun `a notebook without any position has no map`() {
        assertFalse(mapContent(RestaurantLists(toTry = listOf(resto("Ko", at = null))), MapFilter(), null).anyPin)
    }

    @Test
    fun `a theme list keeps only its pins, and is offered among the filters`() {
        val themes = mapOf(
            "Lu" to listOf(ThemeListMembership("Lu", "list:tokyo", "Tokyo")),
            "Ki" to listOf(ThemeListMembership("Ki", "list:tokyo", "Tokyo")),
        )
        val tokyo = mapContent(lists, MapFilter(fields = RestaurantFilter().toggle(FilterField.LIST, "list:tokyo")), null, themes)
        assertEquals(setOf("Lu", "Ki"), tokyo.ids())
        assertEquals(listOf("", "list:tokyo"), tokyo.options.getValue(FilterField.LIST).map { it.key })
    }

    @Test
    fun `the map library accepts a frame that crosses the 180th meridian`() {
        val bounds = Bounds.of(mapPins(listOf(resto("Suva", at = -18.1 to 178.4), resto("Lau", at = -17.6 to -178.8))).pins)!!
        val frame = LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west)
        assertEquals(2.8, frame.longitudeSpan, 1e-6)
    }
}
