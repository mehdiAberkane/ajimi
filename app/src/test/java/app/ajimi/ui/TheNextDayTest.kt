package app.ajimi.ui

import androidx.lifecycle.SavedStateHandle
import app.ajimi.data.BudgetRepository
import app.ajimi.data.OutingRepository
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
import app.ajimi.domain.tonight.TonightVotes
import app.ajimi.ui.outing.CalendarViewModel
import app.ajimi.ui.tonight.TonightViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** L'appli reste en mémoire et le jour change (AJI-131) : « Ce soir ? » et l'agenda suivent, sans redémarrer. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TheNextDayTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())

    @Volatile
    private var now = LocalDateTime.of(2026, 11, 30, 20, 0)
    private val today = Today { now }

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    private fun onScreen(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        phone.start()
        block()
    }

    /** L'appli passe en arrière-plan : au bout de 5 s, l'écran n'observe plus rien. */
    private fun TestScope.away() = testScheduler.advanceTimeBy(6_000)

    private fun calendar(saved: SavedStateHandle = SavedStateHandle()) =
        CalendarViewModel(OutingRepository(phone.db.outingDao(), phone.session), saved, today)

    @Test
    fun `the votes shown are those of this evening, not of the evening before`() = onScreen {
        phone.session.put(EntityType.MEMBER, phone.memberId, MemberEntity(phone.memberId, "Moi"), MemberEntity.serializer())
        val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
        val (lu, ko) = listOf("Lu", "Ko").map { restaurants.save(null, RestaurantFields(it, "", "", "", null, emptyList(), "", "")) }
        // Observé hors du temps simulé du test : l'heure est relue souvent plutôt que chaque minute.
        val soon = Today(everyMillis = 20) { now }
        val screen = TonightViewModel(
            restaurants,
            PersonRepository(phone.db.personDao(), phone.session),
            VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session)),
            ThemeListRepository(phone.db.themeListDao(), phone.session),
            TonightVoteRepository(phone.db.tonightVoteDao(), phone.session),
            phone.db.memberDao(),
            ObserveNotebookStatus(phone.meta),
            soon,
            CurrentLocation(RuntimeEnvironment.getApplication()),
            TonightRadiusStore(RuntimeEnvironment.getApplication()),
            BudgetRepository(phone.db.budgetDao(), phone.session, soon),
        )
        assertNull(screen.state.value, "pas « carnet vide » avant d'avoir lu")
        assertEquals(2, screen.state.first { it != null }?.total)

        screen.vote(lu) {}
        screen.votesState.first { it.mine == setOf(lu) }

        now = now.plusDays(1)
        screen.votesState.first { it.mine.isEmpty() && it.tally.isEmpty() }
        screen.vote(ko) {}
        screen.votesState.first { it.mine == setOf(ko) }
    }

    @Test
    fun `the calendar moves to the new day, and to its month`() = onScreen {
        val screen = calendar()
        val before = screen.state.first { it != null }!!
        assertEquals(now.toLocalDate() to now.toLocalDate(), before.today to before.selected)

        away()
        now = now.plusDays(1)
        val after = screen.state.first { it?.today == LocalDate.of(2026, 12, 1) }!!
        assertEquals(LocalDate.of(2026, 12, 1), after.selected)
        assertEquals(YearMonth.of(2026, 12), after.month)
    }

    @Test
    fun `a chosen day stays chosen the next day, and after the app was closed by Android`() = onScreen {
        val saved = SavedStateHandle()
        val screen = calendar(saved)
        screen.nextMonth()
        screen.nextMonth()
        assertEquals(LocalDate.of(2027, 1, 1), screen.state.first { it?.month == YearMonth.of(2027, 1) }!!.selected)
        screen.select(LocalDate.of(2027, 1, 9))

        now = now.plusDays(1)
        val back = calendar(saved).state.first { it != null }!!
        assertEquals(LocalDate.of(2026, 12, 1), back.today)
        assertEquals(LocalDate.of(2027, 1, 9), back.selected)
        assertEquals(YearMonth.of(2027, 1), back.month)

        // Revenir au mois en cours remet sur aujourd'hui.
        val again = calendar(saved)
        again.previousMonth()
        assertEquals(LocalDate.of(2026, 12, 1), again.state.first { it?.month == YearMonth.of(2026, 12) }!!.selected)
    }

    @Test
    fun `an open screen changes at midnight, and the votes at six`() = runTest {
        val start = LocalDateTime.of(2026, 11, 30, 23, 58, 42)
        val clock = Today { start.plus(Duration.ofMillis(currentTime)) }
        assertEquals(listOf(start.toLocalDate(), LocalDate.of(2026, 12, 1)), clock.date.take(2).toList())
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 0), clock.now())

        val evenings = clock.observe(TonightVotes::evening).take(2).toList()
        assertEquals(1L, evenings[1] - evenings[0])
        assertEquals(LocalDateTime.of(2026, 12, 1, 6, 0), clock.now())
    }
}
