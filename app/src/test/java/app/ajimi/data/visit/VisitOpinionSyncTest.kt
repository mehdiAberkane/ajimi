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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Un avis par membre (AJI-164), de bout en bout : deux téléphones hors ligne, puis la synchro. */
@RunWith(RobolectricTestRunner::class)
class VisitOpinionSyncTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val folder = InMemorySyncBackend()

    @AfterTest
    fun close() = phone.close()

    private fun visits(on: TestNotebook) = VisitRepository(on.db.visitDao(), on.session, RatingWriter(on.db.visitDao(), on.session))
    private fun restaurants(on: TestNotebook) = RestaurantRepository(on.db.restaurantDao(), on.session)
    private suspend fun opinions(on: TestNotebook, resto: String) = visits(on).observeForRestaurant(resto).first().single().opinions

    private suspend fun sync(on: TestNotebook) = assertTrue(
        on.syncRunner(object : NoTransports() {
            override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
        }).run(),
    )

    @Test
    fun `two members write offline and neither opinion is lost`() = runTest {
        phone.start()
        val resto = restaurants(phone).save(null, RestaurantFields("Lu", "", "", "", null, emptyList(), "", ""))
        val visit = visits(phone).save(null, resto, VisitFields(20_000, null, ""))
        sync(phone)
        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            sync(other)
            // Chacun de son côté, sans synchro entre les deux.
            visits(phone).giveOpinion(visit, "Trop salé")
            visits(other).giveOpinion(visit, "Parfait")
            sync(phone)
            sync(other)
            sync(phone)
            val both = mapOf(phone.memberId to "Trop salé", other.memberId to "Parfait")
            assertEquals(both, opinions(phone, resto))
            assertEquals(both, opinions(other, resto))
            assertEquals("Trop salé", visits(phone).myOpinion(visit))
            assertEquals("Parfait", visits(other).myOpinion(visit))
            assertEquals(setOf("Trop salé", "Parfait"), restaurants(phone).observeSearchTexts().first().map { it.opinion }.toSet())

            // Retirer le mien laisse le sien, et je peux en redonner un.
            visits(phone).giveOpinion(visit, "")
            sync(phone)
            sync(other)
            assertEquals(mapOf(other.memberId to "Parfait"), opinions(other, resto))
            visits(phone).giveOpinion(visit, "Finalement, bon")
            assertEquals("Finalement, bon", visits(phone).myOpinion(visit))
        }
    }

    @Test
    fun `an opinion follows its visit to the trash`() = runTest {
        phone.start()
        val resto = restaurants(phone).save(null, RestaurantFields("Lu", "", "", "", null, emptyList(), "", ""))
        val visit = visits(phone).save(null, resto, VisitFields(20_000, null, ""))
        visits(phone).giveOpinion(visit, "Parfait")
        visits(phone).delete(visit)
        assertTrue(restaurants(phone).observeSearchTexts().first().isEmpty())
        assertTrue(phone.db.visitDao().observeOpinions(resto).first().isEmpty())
    }
}
