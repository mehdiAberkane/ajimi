package app.ajimi.data.restaurant

import app.ajimi.data.CuisineRepository
import app.ajimi.data.NoTransports
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.ui.restaurant.filterWithoutCuisine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Donner un type de cuisine à plusieurs restos d'un coup (AJI-69). */
@RunWith(RobolectricTestRunner::class)
class CuisineAssignTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val cuisines = CuisineRepository(phone.db.cuisineDao(), phone.session)

    @AfterTest
    fun close() = phone.close()

    private suspend fun cuisinesByName(): Map<String, String> =
        restaurants.observeLists().first().let { it.toTry + it.tried }.associate { it.restaurant.name to it.restaurant.cuisine }

    private fun fields(name: String, cuisine: String = "") = RestaurantFields(name, "", "", cuisine, null, emptyList(), "", "")

    private suspend fun journalSize() = phone.db.backupDao().journalAfter("", "", 10_000).size

    @Test
    fun `hundreds of restaurants take a type in one go, without replacing one already filled`() = runTest {
        phone.start()
        val ids = (1..300).map { restaurants.save(null, fields("Resto $it", if (it % 100 == 0) "Thaï" else "")) }
        val requests = phone.syncRequests
        val entries = journalSize()

        assertEquals(297, cuisines.assign(ids, "japonais", keepExisting = true))

        val byName = cuisinesByName()
        assertEquals(297, byName.values.count { it == "Japonais" })
        assertEquals(listOf("Resto 100", "Resto 200", "Resto 300"), byName.filterValues { it == "Thaï" }.keys.sorted())
        assertEquals(entries + 297, journalSize())
        assertEquals(requests + 1, phone.syncRequests)

        assertEquals(3, cuisines.assign(ids, "Japonais", keepExisting = false))
        assertEquals(300, cuisinesByName().values.count { it == "Japonais" })
        assertEquals(0, cuisines.assign(ids, "Japonais", keepExisting = false))
    }

    private fun folderOnly(folder: InMemorySyncBackend) = object : NoTransports() {
        override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
    }

    @Test
    fun `the other phone sees the types after a sync`() = runTest {
        phone.start()
        val ids = (1..50).map { restaurants.save(null, fields("Resto $it")) }
        assertEquals(50, cuisines.assign(ids, "Japonais", keepExisting = false))
        val folder = InMemorySyncBackend()
        assertTrue(phone.syncRunner(folderOnly(folder)).run())

        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            assertTrue(other.syncRunner(folderOnly(folder)).run())
            val received = RestaurantRepository(other.db.restaurantDao(), other.session).observeLists().first().toTry
            assertEquals(50, received.size)
            assertTrue(received.all { it.restaurant.cuisine == "Japonais" })
        }
    }

    @Test
    fun `writes that go together are all kept or all dropped`() = runTest {
        phone.start()
        val entries = journalSize()
        val failure = runCatching {
            phone.session.together {
                repeat(3) { phone.session.patch(EntityType.RESTAURANT, "r$it", mapOf("name" to JsonPrimitive("Resto $it"))) }
                error("coupure")
            }
        }
        assertTrue(failure.isFailure)
        assertEquals(entries, journalSize())
        assertTrue(cuisinesByName().isEmpty())
    }

    @Test
    fun `a new type joins the list, and an invalid one writes nothing`() = runTest {
        phone.start()
        val ids = listOf(restaurants.save(null, fields("Lu")))
        assertEquals(1, cuisines.assign(ids, "Péruvien", keepExisting = false))
        assertEquals(1, cuisines.observe().first().single { it.name == "Péruvien" }.restaurants)
        val entries = journalSize()
        assertNull(cuisines.assign(ids, "x".repeat(200), keepExisting = false))
        assertEquals(entries, journalSize())
    }

    @Test
    fun `the without-type filter keeps only restaurants to fill`() {
        fun summary(name: String, cuisine: String, visits: Int) =
            RestaurantSummary(RestaurantEntity(id = name, name = name, cuisine = cuisine), visits, null, null)
        val lists = RestaurantLists(
            toTry = listOf(summary("a", "", 0), summary("b", "Thaï", 0)),
            tried = listOf(summary("c", "Grec", 1), summary("d", "", 1)),
        )
        assertEquals(lists, filterWithoutCuisine(lists, on = false))
        val filtered = filterWithoutCuisine(lists, on = true)
        assertEquals(listOf("a"), filtered.toTry.map { it.restaurant.id })
        assertEquals(listOf("d"), filtered.tried.map { it.restaurant.id })
    }
}
