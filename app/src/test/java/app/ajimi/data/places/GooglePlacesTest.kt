package app.ajimi.data.places

import app.ajimi.sync.firebase.TextStore
import app.ajimi.ui.screens.PlacesKeyProblem
import app.ajimi.ui.screens.problemOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class GooglePlacesTest {

    private class Call(val url: String, val headers: Map<String, String>, val body: String?)

    /** Répond selon l'adresse : `mapstools` ou `places`. */
    private class FakeHttp(var tools: PlacesReply = OK_TOOLS, var places: PlacesReply = PlacesReply(200, "{}")) : PlacesHttp {
        val calls = mutableListOf<Call>()
        override suspend fun send(url: String, headers: Map<String, String>, body: String?): PlacesReply {
            calls += Call(url, headers, body)
            return if (url.contains("mapstools")) tools else places
        }
    }

    private class MemoryStore(var text: String? = null) : TextStore {
        override suspend fun load() = text
        override suspend fun save(value: String) {
            text = value
        }
    }

    /** Un « chiffrement » réversible et visible, pour vérifier que le fichier ne contient pas la clé en clair. */
    private object Reverse : SecretBox {
        override fun seal(plain: String) = "sealed:" + plain.reversed()
        override fun open(sealed: String) = sealed.removePrefix("sealed:").takeIf { it != sealed }?.reversed()
    }

    private val app = AndroidApp("app.ajimi", "00112233445566778899AABBCCDDEEFF00112233")

    @Test
    fun `a link resolves to its place id, in the same order, and an unknown link is told apart`() = runBlocking {
        val http = FakeHttp(
            tools = PlacesReply(
                200,
                """{"entities":[{"place":"places/ChIJAAAAAAAAAAAAAAAAAAAAAA"},{},{"place":"places/bad id!"}],
                |"failedRequests":{"1":{"code":3,"message":"Failed"}}}
                """.trimMargin(),
            ),
        )
        val ids = GooglePlaces(http, app).resolve(KEY, listOf("https://maps.app.goo.gl/a", "https://maps.app.goo.gl/b", "c"))

        assertEquals(listOf(Resolution.Found("ChIJAAAAAAAAAAAAAAAAAAAAAA"), Resolution.Unknown, Resolution.Unknown), ids)
        val call = http.calls.single()
        assertEquals("https://mapstools.googleapis.com/v1:resolveMapsUrls", call.url)
        assertEquals("""{"urls":["https://maps.app.goo.gl/a","https://maps.app.goo.gl/b","c"]}""", call.body)
    }

    @Test
    fun `the key travels in a header with the app identity, never in the address`() = runBlocking {
        val http = FakeHttp()
        GooglePlaces(http, app).check(KEY)

        assertEquals(2, http.calls.size)
        http.calls.forEach { call ->
            assertFalse(call.url.contains(KEY))
            assertEquals(KEY, call.headers["X-Goog-Api-Key"])
            assertEquals("app.ajimi", call.headers["X-Android-Package"])
            assertEquals("00112233445566778899AABBCCDDEEFF00112233", call.headers["X-Android-Cert"])
        }
        // La fiche d'essai ne demande que l'id : le palier gratuit.
        assertEquals("id", http.calls[1].headers["X-Goog-FieldMask"])
        assertEquals("00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33", app.certFingerprint)
    }

    @Test
    fun `more than twenty links at once are refused before calling Google`() = runBlocking {
        val http = FakeHttp()
        try {
            GooglePlaces(http, app).resolve(KEY, List(21) { "u$it" })
            fail()
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(http.calls.isEmpty())
    }

    @Test
    fun `each refusal from Google is told apart`() = runBlocking {
        suspend fun refusal(tools: PlacesReply = OK_TOOLS, places: PlacesReply = PlacesReply(200, "{}")): PlacesKeyProblem? = try {
            GooglePlaces(FakeHttp(tools, places), null).check(KEY)
            null
        } catch (e: IOException) {
            problemOf(e)
        }

        assertEquals(PlacesKeyProblem.INVALID, refusal(tools = error(400, "INVALID_ARGUMENT", "API_KEY_INVALID")))
        assertEquals(PlacesKeyProblem.MAPS_TOOLS_DISABLED, refusal(tools = error(403, "PERMISSION_DENIED", "SERVICE_DISABLED")))
        assertEquals(PlacesKeyProblem.PLACES_DISABLED, refusal(places = error(403, "PERMISSION_DENIED", "BILLING_DISABLED")))
        assertEquals(PlacesKeyProblem.BLOCKED, refusal(places = error(403, "PERMISSION_DENIED", "API_KEY_ANDROID_APP_BLOCKED")))
        assertEquals(PlacesKeyProblem.QUOTA, refusal(places = error(429, "RESOURCE_EXHAUSTED", null)))
        assertEquals(PlacesKeyProblem.NETWORK, refusal(places = PlacesReply(503, "<html>")))
        // Le lien ou le lieu d'essai refusés ne disent rien de la clé : elle passe.
        assertNull(refusal(tools = error(400, "INVALID_ARGUMENT", null), places = PlacesReply(404, "")))
    }

    @Test
    fun `a key is kept sealed only once Google accepts it, and can be cleared`() = runBlocking {
        val store = MemoryStore()
        val http = FakeHttp(tools = error(400, "INVALID_ARGUMENT", "API_KEY_INVALID"))
        val key = PlacesKey(store, Reverse, GooglePlaces(http, app))

        try {
            key.set(KEY)
            fail()
        } catch (_: PlacesRefusedException) {
        }
        assertNull(store.text)
        try {
            key.set("pas une clé")
            fail()
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(1, http.calls.size)

        http.tools = OK_TOOLS
        key.set("  $KEY \n")
        assertFalse(store.text!!.contains(KEY))
        assertEquals(KEY, key.get())
        assertEquals(true, key.isSet.value)

        key.clear()
        assertNull(key.get())
        assertEquals(false, key.isSet.value)
    }

    @Test
    fun `a key that no longer opens counts as no key`() = runBlocking {
        val key = PlacesKey(MemoryStore("abîmé"), Reverse, GooglePlaces(FakeHttp(), app))
        assertNull(key.get())
        assertEquals(false, key.isSet.value)
    }

    private companion object {
        val KEY = "AIza" + "x".repeat(35)
        val OK_TOOLS = PlacesReply(200, """{"entities":[{}]}""")

        fun error(status: Int, name: String, reason: String?): PlacesReply {
            val details = reason?.let { ""","details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"$it"}]""" }.orEmpty()
            return PlacesReply(status, """{"error":{"code":$status,"message":"non","status":"$name"$details}}""")
        }
    }
}
