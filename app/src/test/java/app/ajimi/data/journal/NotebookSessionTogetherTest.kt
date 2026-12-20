package app.ajimi.data.journal

import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Les écritures groupées sont toutes faites ou aucune (AJI-92). */
@RunWith(RobolectricTestRunner::class)
class NotebookSessionTogetherTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)

    @AfterTest
    fun close() = phone.close()

    private fun fields(name: String) = RestaurantFields(name, "", "", "", null, emptyList(), "", "")

    private suspend fun count() = restaurants.observeLists().first().toTry.size

    private suspend fun journal() = phone.db.backupDao().journalAfter("", "", 10_000).size

    @Test
    fun `a failure in the middle leaves nothing, and nested groups join the outer one`() = runTest {
        phone.start()
        restaurants.save(null, fields("Avant"))
        val entries = journal()
        assertFailsWith<IllegalStateException> {
            phone.session.together {
                restaurants.save(null, fields("Un"))
                phone.session.together { restaurants.save(null, fields("Deux")) }
                error("coupure")
            }
        }
        assertEquals(1, count())
        assertEquals(entries, journal())

        phone.session.together {
            restaurants.save(null, fields("Un"))
            phone.session.together { restaurants.save(null, fields("Deux")) }
        }
        assertEquals(3, count())
        assertEquals(entries + 2, journal())
    }
}
