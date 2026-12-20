package app.ajimi.data.takeout

import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.takeout.NewRestaurant
import app.ajimi.domain.takeout.SavedPlace
import app.ajimi.domain.takeout.TakeoutImportPlan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** L'import Takeout écrit par paquets, chacun en une transaction (AJI-92). Lieux inventés. */
@RunWith(RobolectricTestRunner::class)
class TakeoutImporterTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val importer = TakeoutImporter(restaurants, visits, phone.session)

    @AfterTest
    fun close() = phone.close()

    @Test
    fun `a large import is written in chunks, with one sync request`() = runTest {
        phone.start()
        val plan = TakeoutImportPlan(
            toCreate = (1..230).map { NewRestaurant(SavedPlace("Lieu $it", "https://example.test/$it", "", "k$it"), tried = it % 2 == 0) },
            toMarkTried = emptyList(),
            alreadyPresent = 0,
        )
        val progress = mutableListOf<Pair<Int, Int>>()
        val requests = phone.syncRequests
        importer.apply(plan) { done, total -> progress += done to total }

        assertEquals(listOf(100 to 230, 200 to 230, 230 to 230), progress)
        val lists = restaurants.observeLists().first()
        assertEquals(115, lists.tried.size)
        assertEquals(115, lists.toTry.size)
        assertEquals(requests + 1, phone.syncRequests)
    }
}
