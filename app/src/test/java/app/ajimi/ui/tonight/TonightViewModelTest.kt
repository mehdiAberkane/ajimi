package app.ajimi.ui.tonight

import app.ajimi.data.BudgetRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.TonightRadiusStore
import app.ajimi.data.TonightVoteRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.local.MemberEntity
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.tonight.Status
import app.ajimi.domain.visit.VisitFields
import app.ajimi.ui.Today
import app.ajimi.ui.nearby.Locating
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** « Ce soir ? » (AJI-151) : les filtres, le hasard et les votes, sur un vrai carnet. Données inventées. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TonightViewModelTest {
    private val context = RuntimeEnvironment.getApplication()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val today = Today { LocalDateTime.of(2026, 12, 29, 19, 0) }

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    private fun screen() = TonightViewModel(
        restaurants,
        PersonRepository(phone.db.personDao(), phone.session),
        visits,
        ThemeListRepository(phone.db.themeListDao(), phone.session),
        TonightVoteRepository(phone.db.tonightVoteDao(), phone.session),
        phone.db.memberDao(),
        ObserveNotebookStatus(phone.meta),
        today,
        CurrentLocation(context),
        TonightRadiusStore(context),
        BudgetRepository(phone.db.budgetDao(), phone.session, today),
    )

    private suspend fun resto(name: String, cuisine: String = "", price: Int? = null) =
        restaurants.save(null, RestaurantFields(name, "", "", cuisine, price, emptyList(), "", ""))

    private suspend fun TonightViewModel.proposes(vararg names: String) =
        state.filterNotNull().first { of -> of.results.map { it.name }.toSet() == names.toSet() }

    @Test
    fun `each filter narrows the choice, and starting over brings everything back`() = runTest {
        phone.start()
        val lu = resto("Lu", "Chinois", 1)
        resto("Ko", "Japonais", 3)
        resto("Mia", "Italien", 2)
        visits.save(null, lu, VisitFields(20_000, null, ""))
        val screen = screen()
        screen.setRadius(null)
        assertEquals(3, screen.proposes("Lu", "Ko", "Mia").total)

        screen.maxPrice(2)
        screen.proposes("Lu", "Mia")
        screen.status(Status.TO_TRY)
        screen.proposes("Mia")
        screen.reset()
        screen.proposes("Lu", "Ko", "Mia")
        screen.toggleCuisine("Japonais")
        screen.proposes("Ko")
        screen.toggleCuisine("Japonais")
        screen.proposes("Lu", "Ko", "Mia")
    }

    @Test
    fun `chance never gives the same place twice in a row, and a new filter forgets it`() = runTest {
        phone.start()
        resto("Lu", "Chinois")
        resto("Ko", "Japonais")
        val screen = screen()
        screen.setRadius(null)
        screen.proposes("Lu", "Ko")
        screen.pick()
        var before = screen.state.filterNotNull().first { it.picked != null }.picked
        repeat(5) {
            screen.pick()
            before = screen.state.filterNotNull().first { it.picked != null && it.picked != before }.picked
        }
        screen.toggleCuisine(if (before?.name == "Lu") "Chinois" else "Japonais")
        screen.state.filterNotNull().first { it.results.size == 1 && it.picked == null }
    }

    @Test
    fun `a fourth vote is refused, and says so`() = runTest {
        phone.start()
        phone.session.put(EntityType.MEMBER, phone.memberId, MemberEntity(phone.memberId, "Moi"), MemberEntity.serializer())
        val ids = List(4) { resto("Lieu $it") }
        val screen = screen()
        val full = CompletableDeferred<Unit>()
        ids.take(3).forEachIndexed { n, id ->
            screen.vote(id) { error("il reste de la place") }
            screen.votesState.first { it.mine.size == n + 1 }
        }
        screen.vote(ids.last()) { full.complete(Unit) }
        full.await()
        assertEquals(ids.take(3).toSet(), screen.votesState.first { it.mine.isNotEmpty() }.mine)
    }

    @Test
    fun `without permission the position is refused, not searched for ever`() = runTest {
        phone.start()
        val screen = screen()
        screen.locateIfNeeded()
        val around = screen.state.filterNotNull().first { it.reach.around.locating == Locating.DENIED }.reach.around
        assertEquals(false, around.searching)
    }
}
