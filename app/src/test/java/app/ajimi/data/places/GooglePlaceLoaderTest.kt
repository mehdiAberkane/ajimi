package app.ajimi.data.places

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Locale

class GooglePlaceLoaderTest {
    private class Call(val url: String, val headers: Map<String, String>)

    private class FakeHttp(var reply: () -> PlacesReply) : PlacesHttp {
        val calls = mutableListOf<Call>()
        override suspend fun send(url: String, headers: Map<String, String>, body: String?): PlacesReply {
            calls += Call(url, headers)
            return reply()
        }
    }

    private val key = "AIza" + "x".repeat(35)

    private fun loader(http: PlacesHttp, withKey: Boolean = true) = GooglePlaceLoader(GooglePlaces(http, null)) { key.takeIf { withKey } }

    @Test
    fun `a place shows what google says, asking only the listed fields, in the app's language`() = runBlocking {
        val machine = Locale.getDefault()
        val http = FakeHttp {
            PlacesReply(
                200,
                """
                {"displayName":{"text":"Chez Inventé"},"formattedAddress":"1 rue Inventée, 75000 Paris","nationalPhoneNumber":"01 99 00 00 00",
                 "regularOpeningHours":{"weekdayDescriptions":["lundi: 12:00–14:30","mardi: Fermé"]},
                 "websiteUri":"https://exemple.fr","priceLevel":"PRICE_LEVEL_MODERATE","rating":4.4,"userRatingCount":321,
                 "primaryTypeDisplayName":{"text":"Restaurant japonais","languageCode":"fr"},
                 "googleMapsUri":"https://maps.google.com/?cid=1","businessStatus":"OPERATIONAL","inconnu":true}
                """.trimIndent(),
            )
        }
        val state = try {
            // Une langue que l'app ne parle pas donne le français (AJI-137).
            for (locale in listOf(Locale.US, Locale.GERMANY)) {
                Locale.setDefault(locale)
                loader(http).load("ChIJinvente0001")
            }
            Locale.setDefault(Locale.FRANCE)
            loader(http).load("ChIJinvente0001")
        } finally {
            Locale.setDefault(machine)
        }

        assertEquals(
            GoogleInfo.Loaded(
                PlaceInfo(
                    name = "Chez Inventé",
                    address = "1 rue Inventée, 75000 Paris",
                    hours = listOf("lundi: 12:00–14:30", "mardi: Fermé"),
                    phone = "01 99 00 00 00",
                    website = "https://exemple.fr",
                    priceLevel = 2,
                    rating = 4.4,
                    ratingCount = 321,
                    type = "Restaurant japonais",
                    mapsUrl = "https://maps.google.com/?cid=1",
                ),
            ),
            state,
        )
        assertEquals(listOf("en", "fr", "fr"), http.calls.map { it.url.substringAfter("languageCode=") })
        val call = http.calls.last()
        assertEquals("https://places.googleapis.com/v1/places/ChIJinvente0001?languageCode=fr", call.url)
        assertFalse(call.url.contains(key))
        val fields = call.headers.getValue("X-Goog-FieldMask").split(",")
        assertEquals(11, fields.size)
        assertTrue("regularOpeningHours.weekdayDescriptions" in fields)
    }

    @Test
    fun `a closed place, odd values and missing fields stay readable`() = runBlocking {
        val http = FakeHttp { PlacesReply(200, """{"businessStatus":"CLOSED_PERMANENTLY","rating":9,"priceLevel":"PRICE_LEVEL_FREE"}""") }
        assertEquals(GoogleInfo.Loaded(PlaceInfo(closed = true)), loader(http).load("ChIJinvente0001"))
    }

    @Test
    fun `without key or place id nothing is asked, and each failure keeps the page usable`() = runBlocking {
        val http = FakeHttp { throw IOException("hors ligne") }
        assertEquals(GoogleInfo.Hidden, loader(http, withKey = false).load("ChIJinvente0001"))
        assertEquals(GoogleInfo.Hidden, loader(http).load(""))
        // Un Place ID abîmé ne part pas dans une adresse.
        assertEquals(GoogleInfo.Gone, loader(http).load("../../x?key=1"))
        assertTrue(http.calls.isEmpty())

        assertEquals(GoogleInfo.Failed(GoogleInfoProblem.OFFLINE), loader(http).load("ChIJinvente0001"))
        http.reply = { PlacesReply(429, """{"error":{"code":429,"status":"RESOURCE_EXHAUSTED"}}""") }
        assertEquals(GoogleInfo.Failed(GoogleInfoProblem.QUOTA), loader(http).load("ChIJinvente0001"))
        http.reply = { PlacesReply(403, """{"error":{"code":403,"status":"PERMISSION_DENIED"}}""") }
        assertEquals(GoogleInfo.Failed(GoogleInfoProblem.KEY), loader(http).load("ChIJinvente0001"))
        http.reply = { PlacesReply(404, """{"error":{"code":404,"status":"NOT_FOUND"}}""") }
        assertEquals(GoogleInfo.Gone, loader(http).load("ChIJinvente0001"))
        http.reply = { PlacesReply(200, "pas du json") }
        assertEquals(GoogleInfo.Failed(GoogleInfoProblem.OFFLINE), loader(http).load("ChIJinvente0001"))
    }
}
