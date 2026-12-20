package app.ajimi.data.lists

import app.ajimi.data.NoTransports
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.sync.InMemorySyncBackend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Les listes thématiques (AJI-100), écrites dans le journal et partagées par la synchro. */
@RunWith(RobolectricTestRunner::class)
class ThemeListRepositoryTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val lists = ThemeListRepository(phone.db.themeListDao(), phone.session)

    @AfterTest
    fun close() = phone.close()

    private fun fields(name: String) = RestaurantFields(name, "", "", "", null, emptyList(), "", "")

    private fun folderOnly(folder: InMemorySyncBackend) = object : NoTransports() {
        override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
    }

    private suspend fun names(restaurantId: String) = lists.observeMemberships().first()[restaurantId].orEmpty().map { it.name }

    @Test
    fun `a list is created once per name, and an invalid name writes nothing`() = runTest {
        phone.start()
        val tokyo = lists.findOrCreate("Tokyo 2027")!!
        assertEquals(tokyo, lists.findOrCreate("  tokyo  2027 "))
        assertNull(lists.findOrCreate("   "))
        assertNull(lists.findOrCreate("x".repeat(41)))
        assertEquals(listOf("Tokyo 2027"), lists.observeLists().first().map { it.name })
    }

    @Test
    fun `restaurants go in and out of lists, and a deleted list lets them go`() = runTest {
        phone.start()
        val lu = restaurants.save(null, fields("Lu"))
        val ki = restaurants.save(null, fields("Ki"))
        val tokyo = lists.findOrCreate("Tokyo")!!
        val anniv = lists.findOrCreate("Anniversaires")!!

        lists.setLists(lu, setOf(tokyo, anniv))
        lists.setLists(ki, setOf(tokyo))
        assertEquals(listOf("Anniversaires", "Tokyo"), names(lu))
        assertEquals(listOf(1, 2), lists.observeLists().first().map { it.count })

        lists.setLists(lu, setOf(anniv))
        assertEquals(listOf("Anniversaires"), names(lu))
        lists.setLists(lu, setOf(anniv, tokyo))
        assertEquals(listOf("Anniversaires", "Tokyo"), names(lu), "un lien retiré puis remis revient")

        lists.delete(tokyo)
        assertEquals(listOf("Anniversaires"), names(lu))
        assertTrue(names(ki).isEmpty())
        assertEquals(listOf("Anniversaires"), lists.observeLists().first().map { it.name })
        restaurants.delete(lu)
        assertEquals(0, lists.observeLists().first().single().count, "un resto supprimé ne compte plus")
    }

    @Test
    fun `a rename keeps the restaurants, and cannot take the name of another list`() = runTest {
        phone.start()
        val lu = restaurants.save(null, fields("Lu"))
        val tokyo = lists.findOrCreate("Tokyo")!!
        lists.findOrCreate("Osaka")!!
        lists.setLists(lu, setOf(tokyo))
        assertTrue(lists.rename(tokyo, "Japon"))
        assertEquals(listOf("Japon"), names(lu))
        assertFalse(lists.rename(tokyo, "osaka"))
        assertFalse(lists.rename(tokyo, ""))
        // Le nom d'origine, libéré par le renommage, sert à une nouvelle liste, distincte.
        val again = lists.findOrCreate("Tokyo")!!
        assertNotEquals(tokyo, again)
        assertEquals(listOf("Japon", "Osaka", "Tokyo"), lists.observeLists().first().map { it.name })
    }

    @Test
    fun `the other phone sees the lists and their restaurants after a sync`() = runTest {
        phone.start()
        val lu = restaurants.save(null, fields("Lu"))
        val tokyo = lists.findOrCreate("Tokyo")!!
        lists.setLists(lu, setOf(tokyo))
        val folder = InMemorySyncBackend()
        assertTrue(phone.syncRunner(folderOnly(folder)).run())

        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            assertTrue(other.syncRunner(folderOnly(folder)).run())
            val received = ThemeListRepository(other.db.themeListDao(), other.session)
            assertEquals(listOf("Tokyo"), received.observeMemberships().first()[lu].orEmpty().map { it.name })
            // Créée aussi de son côté, la même liste ne fait pas de doublon.
            assertEquals(tokyo, received.findOrCreate("tokyo"))
        }
    }
}
