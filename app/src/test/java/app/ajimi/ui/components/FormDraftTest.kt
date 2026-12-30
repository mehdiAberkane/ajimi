package app.ajimi.ui.components

import android.annotation.SuppressLint
import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import app.ajimi.data.CuisineRepository
import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.OutingRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ShareInbox
import app.ajimi.data.TestNotebook
import app.ajimi.data.TrashRepository
import app.ajimi.data.UndoInbox
import app.ajimi.data.VisitRepository
import app.ajimi.data.geo.AddressSearch
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.places.GooglePlaceLoader
import app.ajimi.data.places.GooglePlaces
import app.ajimi.data.receipt.ReceiptReader
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.restaurant.SharedPlace
import app.ajimi.domain.visit.VisitFields
import app.ajimi.ui.outing.OutingEditViewModel
import app.ajimi.ui.restaurant.DishEditViewModel
import app.ajimi.ui.restaurant.Inviter
import app.ajimi.ui.restaurant.RestaurantEditViewModel
import app.ajimi.ui.restaurant.VisitEditViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Chaque formulaire retrouve sa saisie quand Android a fermé l'app entre-temps (AJI-129). */
@OptIn(ExperimentalCoroutinesApi::class)
@SuppressLint("RestrictedApi")
@RunWith(RobolectricTestRunner::class)
class FormDraftTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val context = RuntimeEnvironment.getApplication()
    private val ratings = RatingWriter(phone.db.visitDao(), phone.session)
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, ratings)
    private val wishes = DishWishRepository(phone.db.dishWishDao(), phone.session)
    private val dishes = DishRepository(phone.db.dishDao(), phone.session, ratings, wishes)
    private val outings = OutingRepository(phone.db.outingDao(), phone.session)
    private val undo = UndoInbox(TrashRepository(phone.db.trashDao(), phone.session))
    private val inbox = ShareInbox()

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    private fun args(vararg values: Pair<String, Any?>) = SavedStateHandle(mapOf(*values))

    /** Android ferme l'app : il ne reste que ce que l'écran a enregistré. */
    private fun SavedStateHandle.afterKill() = SavedStateHandle.createHandle(savedStateProvider().saveState(), Bundle())

    private fun restaurantForm(handle: SavedStateHandle) = RestaurantEditViewModel(
        handle,
        restaurants,
        CuisineRepository(phone.db.cuisineDao(), phone.session),
        inbox,
        AddressSearch(),
        CurrentLocation(context),
        GooglePlaceLoader(GooglePlaces({ _, _, _ -> error("sans clé, rien ne part") }, null)) { null },
    )

    private val persons = PersonRepository(phone.db.personDao(), phone.session)

    private fun visitForm(handle: SavedStateHandle) =
        VisitEditViewModel(handle, visits, persons, ReceiptReader(context), wishes, phone.db.memberDao())

    private suspend fun resto() = restaurants.save(null, RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", ""))

    @Test
    fun `a shared place and what was typed on it survive, though the link is read once`() = runTest {
        phone.start()
        inbox.offer(
            SharedPlace(name = "Takara", address = "1 rue Inventée", url = "https://example.org/x", latitude = 1.0, longitude = 2.0),
        )
        val handle = args("id" to null, "fromShare" to true)
        val form = restaurantForm(handle)
        assertFalse(form.changed, "préremplie, pas encore touchée")
        assertEquals("Takara", restaurantForm(handle.afterKill()).state.value.draft.name)
        form.edit { it.copy(note = "Le midi", priceLevel = 2) }
        assertTrue(form.changed)

        val back = restaurantForm(handle.afterKill())
        assertEquals(form.state.value.draft, back.state.value.draft)
        assertTrue(back.changed)
        back.edit { it.copy(note = "", priceLevel = null) }
        assertFalse(back.changed, "revenue à son point de départ")
    }

    @Test
    fun `a visit in progress stays one, with its draft`() = runTest {
        phone.start()
        val resto = resto()
        val visit = visits.save(null, resto, VisitFields(20_000, null, "À table"), inProgress = true)
        val handle = args("restaurantId" to resto, "visitId" to visit)
        val form = visitForm(handle)
        form.state.first { it.loaded }
        assertFalse(form.changed)
        form.edit { it.copy(dateEpochDay = 0, year = 2022, comment = "Très bon", opinion = "À refaire") }
        form.addPerson("Camille")
        form.inviter(Inviter(person = "Camille"))
        form.party(4)

        val back = visitForm(handle.afterKill())
        assertTrue(back.state.value.inProgress)
        assertEquals("Très bon", back.state.value.draft.comment)
        assertEquals(0L to 2022, with(back.state.value.draft) { dateEpochDay to year })
        assertEquals("À refaire", back.state.value.draft.opinion)
        assertEquals(listOf("Camille"), back.state.value.people)
        assertEquals(Inviter(person = "Camille"), back.state.value.inviter)
        assertEquals(4, back.state.value.party)
        assertTrue(back.changed)
    }

    @Test
    fun `a dish and an outing survive too`() = runTest {
        phone.start()
        val dishHandle = args("visitId" to "v1", "dishId" to null)
        DishEditViewModel(dishHandle, dishes, wishes, undo).apply {
            assertFalse(changed)
            name("Ramen")
            score(8)
        }
        val dish = DishEditViewModel(dishHandle.afterKill(), dishes, wishes, undo)
        assertEquals("Ramen" to 8, dish.state.value.let { it.name to it.score })
        assertTrue(dish.changed)

        val resto = resto()
        val outingHandle = args("id" to null, "dateEpochDay" to 20_500L, "restaurantId" to resto)
        val form = OutingEditViewModel(outingHandle, outings, restaurants, undo)
        form.state.first { it.loaded }
        assertFalse(form.changed)
        form.time(12, 45)
        form.note("Fenêtre")
        val back = OutingEditViewModel(outingHandle.afterKill(), outings, restaurants, undo)
        assertEquals(form.state.value.draft, back.state.first { it.loaded }.draft)
        assertEquals("Chez Lu", back.state.value.restaurant?.name)
        assertTrue(back.changed)
    }

    @Test
    fun `two close taps save once, and delete once`() = runTest {
        phone.start()
        val resto = resto()
        val visit = visitForm(args("restaurantId" to resto, "visitId" to null))
        val saved = MutableStateFlow(0)
        visit.save({ saved.value++ })
        visit.save({ saved.value++ })
        saved.first { it > 0 }
        // L'écran est encore là, le temps de se fermer.
        visit.save({ saved.value++ })
        assertEquals(1, visits.observeForRestaurant(resto).first().size)

        val outing = OutingEditViewModel(args("id" to null, "dateEpochDay" to 20_500L, "restaurantId" to resto), outings, restaurants, undo)
        outing.state.first { it.loaded }
        outing.save { saved.value++ }
        saved.first { it > 1 }
        outing.save { saved.value++ }
        val id = outings.observeFrom(LocalDate.ofEpochDay(20_000)).first().single().outing.id
        val again = OutingEditViewModel(args("id" to id, "dateEpochDay" to null, "restaurantId" to null), outings, restaurants, undo)
        again.state.first { it.loaded }
        again.delete { saved.value++ }
        again.delete { saved.value++ }
        again.save { saved.value++ }
        saved.first { it > 2 }
        assertEquals(3, saved.value)
        assertEquals(emptyList(), outings.observeFrom(LocalDate.ofEpochDay(20_000)).first())
    }

    @Test
    fun `a draft from another version is dropped, not fatal`() = runTest {
        phone.start()
        val handle = args("visitId" to "v1", "dishId" to null, "form" to Bundle().apply { putString("form", "{\"autre\":1}") })
        assertEquals("", DishEditViewModel(handle, dishes, wishes, undo).state.value.name)
    }
}
