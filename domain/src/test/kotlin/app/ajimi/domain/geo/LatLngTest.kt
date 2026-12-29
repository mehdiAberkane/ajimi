package app.ajimi.domain.geo

import app.ajimi.domain.restaurant.Directions
import app.ajimi.domain.restaurant.RestaurantDraft
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.RestaurantShare
import app.ajimi.domain.restaurant.SharedLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Une seule règle pour toute l'app (AJI-145). */
class LatLngTest {
    private val unusable = listOf(
        0.0 to 0.0,
        95.0 to 5.0,
        45.0 to 181.0,
        Double.NaN to 5.0,
        45.0 to Double.POSITIVE_INFINITY,
        null to 5.0,
        45.0 to null,
    )

    @Test
    fun `only a complete position on the globe is usable`() {
        unusable.forEach { (lat, lon) -> assertNull(LatLng.of(lat, lon), "$lat, $lon") }
        listOf(45.0 to 5.0, 0.0 to 5.0, 45.0 to 0.0, -90.0 to -180.0, 90.0 to 180.0).forEach { (lat, lon) ->
            assertEquals(LatLng(lat, lon), LatLng.of(lat, lon))
        }
    }

    @Test
    fun `the form, the directions and a shared card all follow it`() {
        unusable.forEach { (lat, lon) ->
            val form = RestaurantForm.validate(RestaurantDraft(name = "A", latitude = lat, longitude = lon)) as RestaurantForm.Result.Valid
            assertNull(form.fields.latitude, "$lat, $lon")
            assertNull(form.fields.longitude, "$lat, $lon")
            assertEquals("geo:0,0?q=1%20rue%20Inventee", Directions.uri("A", "1 rue Inventee", lat, lon, ""))
            val shared = RestaurantShare.of("A", "1 rue Inventee", "", "", null, "", lat, lon, null, emptyList())
            assertEquals("https://www.google.com/maps/search/?api=1&query=A%2C%201%20rue%20Inventee", shared.link)
        }
    }

    @Test
    fun `the address search leaves out a result without a real position`() {
        val body = """[{"lat":"0","lon":"0","name":"Nulle part"},{"lat":"45.1","lon":"5.7","name":"Ici"}]"""
        assertEquals(listOf("Ici"), Nominatim.parse(body).map { it.name })
    }

    @Test
    fun `one rule says what a Google site is`() {
        listOf("google.com", "www.google.fr", "maps.google.co.jp", "google.com.br", "www.google.cat").forEach {
            assertEquals(true, SharedLink.isGoogleHost(it), it)
        }
        listOf("google.exemple.com", "google.evil", "notgoogle.com", "maps.app.goo.gl").forEach {
            assertEquals(false, SharedLink.isGoogleHost(it), it)
        }
    }
}
