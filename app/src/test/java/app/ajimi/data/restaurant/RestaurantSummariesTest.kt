package app.ajimi.data.restaurant

import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.Criterion
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Les chiffres des listes, calculés par jointures (AJI-94) : mêmes résultats qu'avant. Données inventées. */
@RunWith(RobolectricTestRunner::class)
class RestaurantSummariesTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))

    @AfterTest
    fun close() = phone.close()

    private fun fields(name: String) = RestaurantFields(name, "", "", "", null, emptyList(), "", "")

    @Test
    fun `counts, average and last visit ignore deleted visits and criterion scores`() = runTest {
        phone.start()
        val lu = restaurants.save(null, fields("Lu"))
        val ko = restaurants.save(null, fields("Ko"))
        val first = visits.save(null, lu, VisitFields(20_000, null, ""))
        val second = visits.save(null, lu, VisitFields(20_010, null, ""))
        val gone = visits.save(null, lu, VisitFields(20_020, null, ""))
        visits.rate(first, 6)
        visits.rate(second, 9)
        visits.rate(second, Criterion.entries.first(), 1)
        visits.rate(gone, 1)
        visits.delete(gone)

        val all = restaurants.lists().let { it.toTry + it.tried }.associateBy { it.restaurant.name }
        assertEquals(2, all.getValue("Lu").visitCount)
        assertEquals(7.5, all.getValue("Lu").averageScore)
        assertEquals(20_010L, all.getValue("Lu").lastVisitEpochDay)
        assertEquals(0, all.getValue("Ko").visitCount)
        assertNull(all.getValue("Ko").averageScore)
        assertNull(all.getValue("Ko").lastVisitEpochDay)
        assertEquals(ko, all.getValue("Ko").restaurant.id)
    }

    @Test
    fun `reading once sees what was just written, even with a screen open`() = runTest {
        phone.start()
        val screen = backgroundScope.launch(Dispatchers.Default) { restaurants.observeLists().collect {} }
        repeat(50) { n ->
            restaurants.save(null, fields("Resto $n"))
            assertEquals(n + 1, restaurants.lists().toTry.size)
        }
        screen.cancel()
    }
}
