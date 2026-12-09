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

    @Test
    fun `bounds cover every pin`() {
        val map = MapPins.of(listOf(place("a", 45.0, 5.0), place("b", 48.0, 2.0)))
        assertEquals(Bounds(south = 45.0, west = 2.0, north = 48.0, east = 5.0), map.bounds)
        assertTrue(MapPins.of(listOf(place("a", 45.0, 5.0))).bounds!!.isPoint)
        assertNull(MapPins.of(emptyList()).bounds)
    }
}
