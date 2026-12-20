package app.ajimi.data.visit

import app.ajimi.data.NoTransports
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitFields
import app.ajimi.sync.InMemorySyncBackend
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Une visite commencée à table sur un téléphone, complétée et terminée sur l'autre (AJI-99). */
@RunWith(RobolectricTestRunner::class)
class VisitInProgressTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())

    @AfterTest
    fun close() = phone.close()

    private fun visits(on: TestNotebook) = VisitRepository(on.db.visitDao(), on.session, RatingWriter(on.db.visitDao(), on.session))

    private fun folderOnly(folder: InMemorySyncBackend) = object : NoTransports() {
        override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
    }

    @Test
    fun `a visit started at the table is completed and finished on the other phone`() = runTest {
        phone.start()
        val restaurant = RestaurantRepository(phone.db.restaurantDao(), phone.session)
            .save(null, RestaurantFields("Lu", "", "", "", null, emptyList(), "", ""))
        val mine = visits(phone)
        val id = mine.save(null, restaurant, VisitFields(20_000, null, "Les gyozas"), inProgress = true)
        assertTrue(mine.get(id)!!.inProgress)
        // Modifier une visite sans dire s'il faut la terminer la laisse en cours.
        mine.save(id, restaurant, VisitFields(20_000, 2500, "Les gyozas"))
        assertTrue(mine.get(id)!!.inProgress)

        val folder = InMemorySyncBackend()
        assertTrue(phone.syncRunner(folderOnly(folder)).run())
        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            val theirs = visits(other)
            assertTrue(other.syncRunner(folderOnly(folder)).run())
            assertTrue(theirs.get(id)!!.inProgress, "l'autre téléphone voit la visite en cours")

            theirs.save(id, restaurant, VisitFields(20_000, 2500, "Les gyozas, puis un ramen"), inProgress = false)
            assertTrue(other.syncRunner(folderOnly(folder)).run())
        }
        assertTrue(phone.syncRunner(folderOnly(folder)).run())
        val done = mine.get(id)!!
        assertFalse(done.inProgress)
        assertEquals("Les gyozas, puis un ramen", done.comment)
    }
}
