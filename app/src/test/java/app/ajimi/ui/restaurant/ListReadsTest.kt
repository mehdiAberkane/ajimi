package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.ajimi.data.CuisineRepository
import app.ajimi.data.ListSortStore
import app.ajimi.data.PersonRepository
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.local.RestaurantDao
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

/** AJI-136 : la grosse lecture des listes ne tourne que si une liste est à l'écran. */
@RunWith(RobolectricTestRunner::class)
class ListReadsTest {
    private val reading = AtomicInteger()
    private val started = AtomicInteger()

    private inner class Counting(private val dao: RestaurantDao) : RestaurantDao by dao {
        override fun observeSummaries() = dao.observeSummaries()
            .onStart {
                started.incrementAndGet()
                reading.incrementAndGet()
            }
            .onCompletion { reading.decrementAndGet() }
    }

    private suspend fun until(expected: Int) = withTimeout(15_000) { while (reading.get() != expected) delay(20) }

    @Test
    fun `no list is read while none is shown, and the types are known while one is`() = runBlocking {
        TestNotebook(UuidV7.generate(), UuidV7.generate()).start().use { notebook ->
            val repository = RestaurantRepository(Counting(notebook.db.restaurantDao()), notebook.session)
            val id = repository.save(null, RestaurantFields("Chez Lu", "", "", "Ramen", null, emptyList(), "", ""))
            val viewModel = RestaurantListViewModel(
                repository,
                PersonRepository(notebook.db.personDao(), notebook.session),
                CuisineRepository(notebook.db.cuisineDao(), notebook.session),
                ThemeListRepository(notebook.db.themeListDao(), notebook.session),
                ListSortStore(RuntimeEnvironment.getApplication()),
                SavedStateHandle(),
            )
            delay(300)
            assertEquals(0, started.get(), "rien n'est affiché, rien n'est lu")

            val screen = CoroutineScope(Dispatchers.Default)
            screen.launch { viewModel.state.collect {} }
            withTimeout(15_000) { viewModel.state.first { it?.hasRestaurants == true } }
            until(1)
            viewModel.toggle(id)
            assertEquals(1, viewModel.replaced("Bistrot"))
            assertEquals(0, viewModel.replaced("Ramen"))

            screen.cancel()
            // Le délai qui survit à une rotation de l'écran, puis plus rien.
            until(0)
            assertEquals(listOf("Chez Lu"), repository.names().map { it.name })
            assertEquals(1, started.get())
            viewModel.viewModelScope.cancel()
        }
    }
}
