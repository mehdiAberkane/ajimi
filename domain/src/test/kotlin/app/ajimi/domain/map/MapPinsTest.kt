package app.ajimi.domain.map

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapPinsTest {

    private fun place(id: String, lat: Double?, lon: Double?, visits: Int = 0, average: Double? = null) =
        MapPlace(id, id.uppercase(), lat, lon, visits, average)

    @Test
    fun `pins are sorted into to-try, tried and loved`() {
        val pins = MapPins.of(
            listOf(
                place("a", 48.85, 2.35),
                place("b", 48.86, 2.34, visits = 2, average = 6.5),
                place("c", 48.87, 2.33, visits = 1, average = 7.0),
                place("d", 48.88, 2.32, visits = 1),
            ),
        ).pins.associate { it.id to it.kind }
        assertEquals(mapOf("a" to PinKind.TO_TRY, "b" to PinKind.TRIED, "c" to PinKind.LOVED, "d" to PinKind.TRIED), pins)
    }

    @Test
    fun `places without a usable position are counted, not pinned`() {
        val map = MapPins.of(
            listOf(
                place("ok", 45.0, 5.0),
                place("none", null, null),
                place("half", 45.0, null),
                place("zero", 0.0, 0.0),
                place("out", 95.0, 5.0),
                place("nan", Double.NaN, 5.0),
            ),
        )
        assertEquals(listOf("ok"), map.pins.map { it.id })
        assertEquals(5, map.withoutPosition)
    }

    private fun zone(vararg places: MapPlace) = MapPins.of(places.toList()).mainZone

    private val reunion = place("reunion", -21.1, 55.5)

    @Test
    fun `a far away place does not move the opening zone`() {
        val france = arrayOf(place("paris", 48.85, 2.35), place("lyon", 45.76, 4.84), place("nantes", 47.22, -1.55))
        val expected = Bounds(south = 45.76, west = -1.55, north = 48.85, east = 4.84)
        assertEquals(expected, zone(*france, reunion))
        assertEquals(expected, zone(reunion, *france))
    }

    @Test
    fun `a city with most of the places is framed alone`() {
        val zone = zone(
            reunion,
            place("lyon", 45.76, 4.84),
            place("a", 48.85, 2.35),
            place("b", 48.87, 2.30),
            place("c", 48.80, 2.13),
        )
        assertEquals(Bounds(south = 48.80, west = 2.13, north = 48.87, east = 2.35), zone)
    }

    @Test
    fun `a scattered notebook opens on its fullest zone`() {
        val zone = zone(
            place("tokyo", 35.68, 139.76),
            reunion,
            place("new-york", 40.71, -74.0),
            place("paris", 48.85, 2.35),
            place("lyon", 45.76, 4.84),
        )
        assertEquals(Bounds(south = 45.76, west = 2.35, north = 48.85, east = 4.84), zone)
    }

    @Test
    fun `the opening zone of one place is a point, and of none is nothing`() {
        assertTrue(zone(place("a", 45.0, 5.0))!!.isPoint)
        assertNull(zone())
        assertNull(zone(place("a", null, null)))
    }
}
