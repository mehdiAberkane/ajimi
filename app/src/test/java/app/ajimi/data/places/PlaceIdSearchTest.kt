package app.ajimi.data.places

import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.sync.firebase.TextStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class PlaceIdSearchTest {
    private val phone = TestNotebook("01a00000-0000-7000-8000-000000000001", "01a00000-0000-7000-8000-000000000002")
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)

    private class MemoryStore(var text: String? = null) : TextStore {
        override suspend fun load() = text
        override suspend fun save(value: String) {
            text = value
        }
    }

    /**
     * Un faux Google : un lien `…/mort…` n'est pas reconnu, `…/plus-tard…` demande de réessayer, les autres donnent
     * un Place ID tiré du lien. Compte chaque lien demandé.
     */
    private class FakeGoogle : PlacesHttp {
        val asked = mutableListOf<String>()
        var calls = 0
        var refuse = false

        /** Le code des liens `…/mort…`. */
        var deadCode = 3
        var nonsense = false

        override suspend fun send(url: String, headers: Map<String, String>, body: String?): PlacesReply {
            calls++
            if (refuse) return PlacesReply(429, """{"error":{"code":429,"status":"RESOURCE_EXHAUSTED"}}""")
            if (nonsense) return PlacesReply(200, """{"autre":"forme"}""")
            val urls = Json.parseToJsonElement(body!!).jsonObject.getValue("urls").jsonArray.map { it.jsonPrimitive.content }
            asked += urls
            val entities = urls.joinToString(",") { link ->
                when {
                    "mort" in link || "plus-tard" in link -> "{}"
                    else -> """{"place":"places/ChIJ${link.substringAfterLast('/').padStart(10, '0')}"}"""
                }
            }
            val failures = urls.withIndex().filter { "mort" in it.value || "plus-tard" in it.value }.joinToString(",") { (i, link) ->
                """"$i":{"code":${if ("mort" in link) deadCode else 13},"message":"non"}"""
            }
            return PlacesReply(200, """{"entities":[$entities],"failedRequests":{$failures}}""")
        }
    }

    private val google = FakeGoogle()
    private val memory = MemoryStore()

    private fun search(key: String? = KEY) = PlaceIdSearch(phone.db.restaurantDao(), phone.session, GooglePlaces(google, null), {
        key
    }, memory, CoroutineScope(Dispatchers.Unconfined))

    private suspend fun add(name: String, url: String, now: Long): String =
        restaurants.save(null, RestaurantFields(name, "", "", "", null, emptyList(), "", "", sourceUrl = url), now = now)

    @AfterTest
    fun close() = phone.close()

    @Test
    fun `three batches fill 250 restaurants, never ask a link twice, and a dead link does not stop a batch`() = runTest {
        phone.start()
        repeat(250) { add("Resto $it", "https://www.google.com/maps/place/r$it", now = 1_000L + it) }
        add("Mort", "https://www.google.com/maps/place/mort", now = 1_050L)
        add("Sans lien", "", now = 1_101L)
        add("Site", "https://exemple.fr/resto", now = 1_102L)
        val search = search()

        assertEquals(PlaceIdCounts(remaining = 251, unresolved = 0), search.counts.first())
        val first = search.batch()
        assertEquals(PlaceIdBatch(found = 99, unresolved = 1, later = 0), first)
        assertEquals(PlaceIdCounts(remaining = 151, unresolved = 1), search.counts.first())
        assertEquals(PlaceIdBatch(found = 100, unresolved = 0, later = 0), search.batch())
        assertEquals(PlaceIdBatch(found = 51, unresolved = 0, later = 0), search.batch())

        assertEquals(PlaceIdCounts(remaining = 0, unresolved = 1), search.counts.first())
        assertEquals(251, google.asked.size)
        assertEquals(google.asked.size, google.asked.toSet().size)
        assertTrue(google.asked.none { "exemple.fr" in it })
        assertEquals(5 + 5 + 3, google.calls)
        val all = phone.db.restaurantDao().observeSummaries().first().map { it.restaurant }
        assertEquals(250, all.count { it.placeId.startsWith("ChIJ") })
        assertEquals(PlaceIdBatch(0, 0, 0), search.batch())
    }

    @Test
    fun `a place id already there is never replaced, and a link to retry stays in the queue`() = runTest {
        phone.start()
        val kept = add("Gardé", "https://www.google.com/maps/place/garde", now = 1)
        phone.session.patch(EntityType.RESTAURANT, kept, mapOf(PlaceIdSearch.FIELD to JsonPrimitive("ChIJdeja-la-0001")))
        add("Plus tard", "https://www.google.com/maps/place/plus-tard", now = 2)
        val search = search()

        assertEquals(PlaceIdBatch(found = 0, unresolved = 0, later = 1), search.batch())
        assertEquals(PlaceIdCounts(remaining = 1, unresolved = 0), search.counts.first())
        assertEquals("ChIJdeja-la-0001", restaurants.get(kept)!!.placeId)
        assertEquals(listOf("https://www.google.com/maps/place/plus-tard"), google.asked)
    }

    @Test
    fun `a refusal stops the batch, and a changed link is asked again`() = runTest {
        phone.start()
        val dead = add("Mort", "https://www.google.com/maps/place/mort", now = 1)
        val search = search()
        search.batch()
        assertEquals(PlaceIdCounts(remaining = 0, unresolved = 1), search.counts.first())

        // Corrigé à la main : le nouveau lien repart dans la file.
        phone.session.patch(EntityType.RESTAURANT, dead, mapOf("sourceUrl" to JsonPrimitive("https://maps.app.goo.gl/nouveau1")))
        assertEquals(PlaceIdCounts(remaining = 1, unresolved = 0), search.counts.first())

        google.refuse = true
        val refused = assertFailsWith<PlacesRefusedException> { search.batch() }
        assertEquals(PlacesRefusal.QUOTA, refused.reason)
        assertFailsWith<IOException> { search(key = null).batch() }
    }

    /** AJI-126 */
    @Test
    fun `a passing error marks nothing, and lets the other links go first`() = runTest {
        phone.start()
        repeat(PlaceIdSearch.BATCH) { add("Mort $it", "https://www.google.com/maps/place/mort$it", now = 1L + it) }
        add("Bon", "https://www.google.com/maps/place/bon", now = 0)
        val search = search()
        google.nonsense = true
        assertFailsWith<IOException> { search.batch() }
        google.nonsense = false
        // DEADLINE_EXCEEDED, PERMISSION_DENIED, RESOURCE_EXHAUSTED, UNAVAILABLE.
        for (code in listOf(4, 7, 8, 14)) {
            google.deadCode = code
            assertEquals(0, search.batch().unresolved)
        }
        assertEquals(PlaceIdCounts(remaining = 100, unresolved = 0), search.counts.first(), "« Bon » a été trouvé malgré les autres")
        assertEquals(null, memory.text)
    }

    @Test
    fun `links refused before can be asked again`() = runTest {
        phone.start()
        add("Mort", "https://www.google.com/maps/place/mort", now = 1)
        add("Mort aussi", "https://www.google.com/maps/place/mort2", now = 2)
        val search = search()
        search.batch()
        assertEquals(PlaceIdCounts(remaining = 0, unresolved = 2), search.counts.first())
        google.asked.clear()
        search.retryUnresolved()
        assertEquals(PlaceIdBatch(found = 0, unresolved = 2, later = 0), search.state.first { !it.running }.last)
        assertEquals(2, google.asked.size)
        assertEquals(PlaceIdCounts(remaining = 0, unresolved = 2), search.counts.first())
    }

    @Test
    fun `a batch started from the screen reports its progress and its result`() = runTest {
        phone.start()
        add("Un", "https://www.google.com/maps/place/un", now = 1)
        val search = search()
        search.start()
        val run = search.state.first { !it.running }
        assertEquals(PlaceIdRun(running = false, done = 1, total = 1, last = PlaceIdBatch(1, 0, 0)), run)

        google.refuse = true
        add("Deux", "https://www.google.com/maps/place/deux", now = 2)
        search.start()
        assertTrue(search.state.first { !it.running }.failure is PlacesRefusedException)
    }

    private companion object {
        val KEY = "AIza" + "x".repeat(35)
    }
}
