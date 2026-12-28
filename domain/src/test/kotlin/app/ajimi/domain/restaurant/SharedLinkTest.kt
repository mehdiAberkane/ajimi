package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedLinkTest {

    @Test
    fun `a Google Maps share gives name, address and link`() {
        val place = SharedLink.parse("Chez Lu\n12 Rue Oberkampf, 75011 Paris\nhttps://maps.app.goo.gl/AbCdEf123")
        assertEquals(SharedPlace("Chez Lu", "12 Rue Oberkampf, 75011 Paris", "https://maps.app.goo.gl/AbCdEf123"), place)
    }

    @Test
    fun `a full Google Maps link gives the place name and its coordinates`() {
        val place = SharedLink.parse(
            "https://www.google.com/maps/place/Chez+Lu/@48.8650,2.3770,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d48.8651!4d2.3772",
        )
        assertEquals("Chez Lu", place.name)
        assertEquals(48.8651, place.latitude)
        assertEquals(2.3772, place.longitude)
    }

    @Test
    fun `OpenStreetMap and geo links give coordinates`() {
        val osm = SharedLink.parse("https://www.openstreetmap.org/?mlat=48.85&mlon=2.35#map=19/48.85/2.35")
        assertEquals(48.85 to 2.35, osm.latitude to osm.longitude)
        val osmMap = SharedLink.parse("https://www.openstreetmap.org/node/123#map=18/45.76/4.83")
        assertEquals(45.76 to 4.83, osmMap.latitude to osmMap.longitude)
        val geo = SharedLink.parse("geo:45.7600,4.8300?q=45.7600,4.8300(Le+Bouchon)")
        assertEquals("Le Bouchon", geo.name)
        assertEquals(45.76, geo.latitude)
    }

    /** AJI-144 */
    @Test
    fun `the middle of a searched map is not the place`() {
        for (url in listOf(
            "https://www.google.com/maps/search/ramen/@48.8566,2.3522,14z",
            "https://www.google.com/maps/@48.8566,2.3522,14z",
            "https://www.google.com/maps/dir/Paris/Lyon/@48.8566,2.3522,14z",
        )) {
            val place = SharedLink.parse(url)
            assertEquals(null to null, place.latitude to place.longitude, url)
            assertEquals(url, place.url)
        }
        val place = SharedLink.parse("https://www.google.com/maps/place/Chez+Lu/@48.8650,2.3770,17z")
        assertEquals(48.865 to 2.377, place.latitude to place.longitude)
    }

    @Test
    fun `an empty position leaves the one in the query`() {
        val geo = SharedLink.parse("geo:0.0,0.0?q=48.85,2.35(Chez X)")
        assertEquals(48.85 to 2.35, geo.latitude to geo.longitude)
        assertEquals("Chez X", SharedLink.parse("geo:0.0,0.0?q=48.85,2.35(Chez+X)").name)
    }

    @Test
    fun `an Instagram profile gives its account name`() {
        assertEquals("chezlu.paris", SharedLink.parse("https://www.instagram.com/chezlu.paris/?igsh=abc").name)
        assertEquals("", SharedLink.parse("https://www.instagram.com/p/Cxyz/").name)
    }

    @Test
    fun `a website keeps its link and the subject as name`() {
        val place = SharedLink.parse("Regarde ça : https://chezlu.fr/menu.", subject = "Chez Lu — bistrot")
        assertEquals("Regarde ça :", place.name)
        assertEquals("https://chezlu.fr/menu", place.url)
        assertEquals("Chez Lu — bistrot", SharedLink.parse("https://chezlu.fr", subject = "Chez Lu — bistrot").name)
    }

    @Test
    fun `unsafe or absurd links are dropped`() {
        assertEquals("", SharedLink.parse("javascript:alert(1)").url)
        assertFalse(SharedLink.isSafeUrl("file:///etc/passwd"))
        assertFalse(SharedLink.isSafeUrl("https://" + "a".repeat(SharedLink.URL_MAX)))
        assertTrue(SharedLink.isSafeUrl("https://chezlu.fr"))
        val zero = SharedLink.parse("geo:0,0?q=Chez+Lu")
        assertEquals(null, zero.latitude)
        assertEquals("Chez Lu", zero.name)
        assertEquals(null, SharedLink.parse("https://www.openstreetmap.org/?mlat=123.0&mlon=2.0").latitude)
    }

    @Test
    fun `long and short Google Maps links are recognised`() {
        listOf(
            "https://www.google.com/maps/place/Chez+Lu/data=!4m2!3m1!1s0x0:0x0",
            "https://www.google.com/maps/search/48.85,2.35",
            "https://google.fr/maps?q=Chez+Lu",
            "https://www.google.co.uk/maps/place/Chez+Lu",
            "https://maps.google.com/?cid=123",
            "HTTPS://MAPS.APP.GOO.GL/AbCdEf123",
            "https://goo.gl/maps/AbCdEf",
        ).forEach { assertTrue(SharedLink.isGoogleMaps(it), it) }
    }

    @Test
    fun `other links are not taken for Google Maps`() {
        listOf(
            "",
            "https://chezlu.fr/maps/",
            "https://www.google.com/search?q=maps",
            "https://www.google.com/mapsfake",
            "https://goo.gl/AbCdEf",
            "https://google.exemple.com/maps/place/Chez+Lu",
            "https://maps.google.com.exemple.fr/maps",
            "https://www.google.com@exemple.fr/maps/",
            "https://www.openstreetmap.org/?mlat=48.85&mlon=2.35",
            "geo:48.85,2.35",
            "javascript:alert(1)",
        ).forEach { assertFalse(SharedLink.isGoogleMaps(it), it) }
    }
}
