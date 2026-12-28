package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.domain.dish.DishFields
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Modifier ce qui vient d'être supprimé (AJI-128). */
@RunWith(RobolectricTestRunner::class)
class DeletedMeanwhileTest {
    private val phone = TestNotebook("01a00000-0000-7000-8000-000000000001", "01a00000-0000-7000-8000-000000000002")
    private val session: NotebookSession get() = phone.session
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), session)
    private val visits = VisitRepository(phone.db.visitDao(), session, RatingWriter(phone.db.visitDao(), session))
    private val fields = RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", "")

    @AfterTest
    fun close() = phone.close()

    @Test
    fun `saving a restaurant deleted meanwhile makes no second one`() = runTest {
        phone.start()
        val id = restaurants.save(null, fields)
        restaurants.delete(id)
        val entries = phone.db.backupDao().journalCount()
        assertFailsWith<DeletedMeanwhileException> { restaurants.save(id, fields.copy(note = "Ajouté trop tard")) }
        assertEquals(emptyList(), phone.db.restaurantDao().observeSummaries().first())
        assertEquals(entries, phone.db.backupDao().journalCount())
    }

    @Test
    fun `saving a visit deleted meanwhile makes no second one, nor half of its writes`() = runTest {
        phone.start()
        val place = restaurants.save(null, fields)
        val visit = VisitFields(20_000, pricePaidCents = null, comment = "")
        val id = visits.save(null, place, visit)
        visits.delete(id)
        assertFailsWith<DeletedMeanwhileException> {
            visits.together {
                visits.giveOpinion(id, "Écrit avant")
                visits.save(id, place, visit)
            }
        }
        assertEquals(emptyList(), phone.db.backupDao().visits())
        assertNull(phone.db.visitDao().opinion("opinion:$id:${phone.memberId}"))
    }
}
