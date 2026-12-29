package app.ajimi.domain.geo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NearbyTest {
    private val here = LatLng(48.8566, 2.3522)

    /** Un point à [km] kilomètres au nord. */
    private fun north(km: Double) = here.latitude + km / 111.195

    @Test
    fun `restaurants within the radius come nearest first, the others are left out`() {
        val list = Nearby.around(
            here,
            listOf(
                NearbyCandidate("loin", north(3.0), here.longitude, ""),
                NearbyCandidate("près", north(0.4), here.longitude, ""),
                NearbyCandidate("moyen", north(1.5), here.longitude, ""),
                NearbyCandidate("sans", null, null, "https://maps.google.com/?cid=1"),
                NearbyCandidate("zéro", 0.0, 0.0, ""),
            ),
            radiusKm = 2,
        )
        assertEquals(listOf("près", "moyen"), list.results.map { it.id })
        assertEquals(2, list.withoutPosition)
        assertTrue(list.results.none { it.approximate })
        assertEquals(0.4, list.results.first().distanceKm, 0.01)
    }

    @Test
    fun `a link position stands in when there is no real one, and a real one wins`() {
        val link = "https://www.google.com/maps/place/X/data=!4m2!3m1!1s0x47e66e2964e34e2d:0x8ddca9ee380ef7e0"
        val fromLink = NearbyCandidate("lien", null, null, link).position()!!
        assertTrue(fromLink.approximate)
        val real = NearbyCandidate("vrai", 45.0, 5.0, link).position()!!
        assertEquals(PlacePosition(LatLng(45.0, 5.0), approximate = false), real)

        val list = Nearby.around(fromLink.at, listOf(NearbyCandidate("lien", null, null, link)), radiusKm = 1)
        assertEquals(listOf(NearbyResult("lien", 0.0, true)), list.results)
    }

    @Test
    fun `distances read naturally`() {
        assertEquals("50 m", Nearby.label(0.01, approximate = false))
        assertEquals("850 m", Nearby.label(0.849, approximate = false))
        assertEquals("≈ 800 m", Nearby.label(0.849, approximate = true))
        assertEquals("1 km", Nearby.label(0.99, approximate = false))
        assertEquals("1,2 km", Nearby.label(1.24, approximate = false))
        assertEquals("9,9 km", Nearby.label(9.94, approximate = false))
        assertEquals("10 km", Nearby.label(9.96, approximate = false))
        assertEquals("10 km", Nearby.label(10.0, approximate = false))
        assertEquals("≈ 12 km", Nearby.label(12.4, approximate = true))
        assertEquals(listOf(1, 2, 5, 10, 20), Nearby.RADII_KM)
        assertTrue(Nearby.DEFAULT_RADIUS_KM in Nearby.RADII_KM)
    }
}
