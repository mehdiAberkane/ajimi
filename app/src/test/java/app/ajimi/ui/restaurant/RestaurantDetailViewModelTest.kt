package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import app.ajimi.AppShortcuts
import app.ajimi.R
import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.PhotoRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.TrashRepository
import app.ajimi.data.UndoInbox
import app.ajimi.data.VisitRepository
import app.ajimi.data.photo.PhotoImporter
import app.ajimi.data.places.PlacesAccess
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** La fiche d'un resto (AJI-151) : ce qu'on y fait arrive au carnet, et s'annule. Données inventées. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RestaurantDetailViewModelTest {
    private val context = RuntimeEnvironment.getApplication()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val status = ObserveNotebookStatus(phone.meta)
    private val ratings = RatingWriter(phone.db.visitDao(), phone.session)
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, ratings)
    private val wishes = DishWishRepository(phone.db.dishWishDao(), phone.session)
    private val undo = UndoInbox(TrashRepository(phone.db.trashDao(), phone.session))

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    private fun screen(id: String, visitId: String? = null) = RestaurantDetailViewModel(
        SavedStateHandle(mapOf("id" to id, "visitId" to visitId)),
        restaurants,
        visits,
        PersonRepository(phone.db.personDao(), phone.session),
        DishRepository(phone.db.dishDao(), phone.session, ratings, wishes),
        PhotoRepository(phone.db.photoDao(), PhotoImporter(context, phone.photos), phone.session),
        phone.db.memberDao(),
        status,
        PlacesAccess(context, phone.db.restaurantDao(), phone.session),
        ThemeListRepository(phone.db.themeListDao(), phone.session),
        wishes,
        undo,
        AppShortcuts(context, restaurants, status),
    )

    private suspend fun lu() = restaurants.save(null, RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", ""))

    private suspend fun RestaurantDetailViewModel.shows(what: (RestaurantDetailState.Loaded) -> Boolean) =
        state.filterIsInstance<RestaurantDetailState.Loaded>().first(what)

    /** « Annuler », en bas de l'écran. */
    private suspend fun undo(message: Int) = undo.pending.filterNotNull().first { it.message == message }.let {
        it.run()
        undo.done(it)
    }

    @Test
    fun `a score is written, and can be put back as it was`() = runTest {
        phone.start()
        val lu = lu()
        val visit = visits.save(null, lu, VisitFields(20_000, null, ""))
        val screen = screen(lu, visit)
        assertEquals(visit, screen.openOn, "ouverte depuis « Souvenirs », sur sa visite")

        screen.rate(visit, 8)
        assertEquals(8.0, screen.shows { it.average != null }.average)
        undo.done(undo.pending.filterNotNull().first())
        screen.rate(visit, 3)
        screen.shows { it.average == 3.0 }
        undo(R.string.undo_rating_changed)
        screen.shows { it.average == 8.0 }
        screen.rate(visit, null)
        screen.shows { it.average == null }
        undo(R.string.undo_rating_removed)
        screen.shows { it.average == 8.0 }
    }

    @Test
    fun `a deleted visit, then the restaurant, come back`() = runTest {
        phone.start()
        val lu = lu()
        val visit = visits.save(null, lu, VisitFields(20_000, null, ""))
        val screen = screen(lu)
        screen.shows { it.visits.size == 1 }

        screen.deleteVisit(visit)
        screen.shows { it.visits.isEmpty() }
        undo(R.string.undo_visit)
        screen.shows { it.visits.size == 1 }

        screen.delete()
        screen.state.first { it == RestaurantDetailState.Gone }
        undo(R.string.undo_restaurant)
        screen.shows { it.visits.size == 1 }
    }

    @Test
    fun `wishes and lists are kept from the page`() = runTest {
        phone.start()
        val screen = screen(lu())
        screen.addWish("Ramen")
        val wish = screen.wishes.first { it.isNotEmpty() }.single()
        assertEquals("Ramen", wish.name)
        screen.removeWish(wish.id)
        screen.wishes.first { it.isEmpty() }

        val created = CompletableDeferred<String?>()
        screen.createList("Tokyo") { created.complete(it) }
        val list = created.await()!!
        screen.setLists(setOf(list))
        assertEquals(listOf("Tokyo"), screen.lists.first { it.mine == setOf(list) }.all.map { it.name })
        screen.setLists(emptySet())
        screen.lists.first { it.all.isNotEmpty() && it.mine.isEmpty() }
    }
}
