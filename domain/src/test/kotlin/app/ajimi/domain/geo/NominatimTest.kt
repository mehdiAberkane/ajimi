package app.ajimi.domain.geo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NominatimTest {

    @Test
    fun `only the searched text is sent`() {
        val url = Nominatim.searchUrl("  Chez Lu  Paris 11 ")!!
        assertTrue(url.startsWith("https://nominatim.openstreetmap.org/search?"))
        assertTrue(url.endsWith("&q=Chez+Lu+Paris+11"))
        assertTrue("email" !in url)
        assertNull(Nominatim.searchUrl("  "))
        assertNull(Nominatim.searchUrl("x".repeat(201)))
    }

    @Test
    fun `results become places`() {
        val body = """
            [{"lat":"48.8651","lon":"2.3772","name":"Chez Lu","display_name":"Chez Lu, 12, Rue Oberkampf, Paris",
              "address":{"house_number":"12","road":"Rue Oberkampf","suburb":"Folie-Méricourt","postcode":"75011","city":"Paris"},
              "extra":1},
             {"lat":"999","lon":"2","name":"absurde"},
             {"lat":"45.76","lon":"4.83","display_name":"Lyon, France","address":{}}]
        """.trimIndent()
        val places = Nominatim.parse(body)
        assertEquals(2, places.size)
        assertEquals(
            Place(
                "Chez Lu",
                "12 Rue Oberkampf, 75011 Paris",
                "Folie-Méricourt",
                48.8651,
                2.3772,
                "Chez Lu, 12, Rue Oberkampf, Paris",
                road = "Rue Oberkampf",
                houseNumber = "12",
            ),
            places[0],
        )
        assertEquals("Lyon, France", places[1].address)
    }

    @Test
    fun `an unexpected answer is an error`() {
        assertFailsWith<IllegalArgumentException> { Nominatim.parse("{\"error\":\"x\"}") }
    }

    @Test
    fun `OSM opening hours come with the place`() {
        assertTrue("extratags=1" in Nominatim.searchUrl("Chez Lu")!!)
        val body = """[{"lat":"48.8","lon":"2.3","name":"Chez Lu","display_name":"Chez Lu, Paris",
            "extratags":{"opening_hours":"Mo-Fr 12:00-14:30","website":null,"contact:phone":"+33 1 99 00 00 00; +33 6 39 98 00 00"}}]"""
        assertEquals("+33 1 99 00 00 00", Nominatim.parse(body).single().phone)
        assertEquals("Mo-Fr 12:00-14:30", Nominatim.parse(body).single().openingHours)
        assertEquals("", Nominatim.parse("""[{"lat":"1","lon":"1"}]""").single().openingHours)
    }

    @Test
    fun `the nearest address is asked for a position, and may not exist`() {
        val url = Nominatim.nearestUrl(LatLng(45.76, 4.84), "en")
        assertTrue(url.startsWith("https://nominatim.openstreetmap.org/reverse?"))
        assertTrue(listOf("lat=45.76", "lon=4.84", "layer=address", "zoom=18", "accept-language=en").all { it in url })
        val body = """{"lat":"45.7601","lon":"4.84","address":{"house_number":"19","road":"Rue Inventée"}}"""
        assertEquals("19" to "Rue Inventée", Nominatim.parseNearest(body)!!.let { it.houseNumber to it.road })
        assertNull(Nominatim.parseNearest("""{"error":"Unable to geocode"}"""))
    }
}
