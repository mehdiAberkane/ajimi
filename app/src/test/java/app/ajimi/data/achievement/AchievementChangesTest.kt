package app.ajimi.data.achievement

import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test

/** Le signal qui réveille le calcul des succès (AJI-91) : une écriture dans le carnet le déclenche, sans relire les tables. */
@RunWith(RobolectricTestRunner::class)
class AchievementChangesTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val repository = AchievementRepository(
        phone.db.achievementDao(),
        phone.db.memberDao(),
        ObserveNotebookStatus(phone.meta),
        phone.db,
    )

    @AfterTest
    fun close() = phone.close()

    @Test
    fun `a write to the notebook signals a change`() = runBlocking {
        phone.start()
        withTimeout(5_000) { repository.changes().first() }
        val next = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { repository.changes().drop(1).first() } }
        yield()
        RestaurantRepository(phone.db.restaurantDao(), phone.session)
            .save(null, RestaurantFields("Resto inventé", "", "", "", null, emptyList(), "", ""))
        next.await()
        repository.observe().first()
        Unit
    }
}
