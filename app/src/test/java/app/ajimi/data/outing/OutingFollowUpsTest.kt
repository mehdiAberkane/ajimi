package app.ajimi.data.outing

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.ajimi.OpenLink
import app.ajimi.data.OpenTarget
import app.ajimi.data.OutingRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.outing.OutingFields
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitDate
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** « C'était comment ? » le lendemain d'une sortie (AJI-96). Données inventées. */
@RunWith(RobolectricTestRunner::class)
class OutingFollowUpsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val outings = OutingRepository(phone.db.outingDao(), phone.session)
    private val evening = LocalDate.of(2026, 12, 8)
    private val nextDay = evening.plusDays(1)

    @AfterTest
    fun close() = phone.close()

    private val manager get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private fun shown() = manager.allNotifications.map { it.extras.getCharSequence("android.text").toString() }

    private suspend fun place(name: String) = restaurants.save(null, RestaurantFields(name, "", "", "", null, emptyList(), "", ""))
    private suspend fun outing(restaurantId: String, title: String = "") =
        outings.save(null, OutingFields(restaurantId, title, evening.toEpochDay(), 20 * 60, "", reminderMinutes = null))

    private suspend fun ready() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        phone.start()
    }

    @Test
    fun `the day after, asks once and opens the visit of that outing`() = runTest {
        ready()
        val id = outing(place("Chez Lu"))
        outing("", title = "Resto à choisir")
        val followUps = OutingFollowUps(app, phone.db)

        followUps.check(LocalTime.NOON, evening)
        followUps.check(LocalTime.of(8, 0), nextDay)
        assertEquals(emptyList(), shown(), "ni le jour même, ni tôt le matin")

        followUps.check(LocalTime.NOON, nextDay)
        assertEquals(listOf("Chez Lu : ajouter la visite et une note."), shown())
        val intent = shadowOf(manager.allNotifications.single().contentIntent).savedIntent
        assertEquals(OpenTarget.OutingVisit(id), OpenLink.read(intent))

        app.getSystemService(NotificationManager::class.java).cancelAll()
        followUps.check(LocalTime.of(16, 0), nextDay)
        OutingFollowUps(app, phone.db).check(LocalTime.NOON, nextDay.plusDays(1))
        assertEquals(emptyList(), shown(), "une seule fois, même après un redémarrage")
    }

    @Test
    fun `nothing to ask once the visit is written, the outing cancelled, or the setting off`() = runTest {
        ready()
        val visited = place("Chez Lu")
        val undated = place("Chez Ko")
        outing(visited)
        outing(undated)
        outings.delete(outing(place("Chez Za")))
        visits.save(null, visited, VisitFields(evening.toEpochDay(), null, ""))
        // Une visite sans date ne dit pas que cette sortie est notée.
        visits.save(null, undated, VisitFields(VisitDate.UNKNOWN, null, ""))
        assertTrue(visits.visitedSince(visited, evening.toEpochDay()))
        assertFalse(visits.visitedSince(visited, nextDay.toEpochDay()))
        assertFalse(visits.visitedSince(undated, evening.toEpochDay()))

        val followUps = OutingFollowUps(app, phone.db)
        followUps.setEnabled(false)
        followUps.check(LocalTime.NOON, nextDay)
        assertEquals(emptyList(), shown())

        followUps.setEnabled(true)
        followUps.check(LocalTime.NOON, nextDay)
        assertEquals(listOf("Chez Ko : ajouter la visite et une note."), shown())
    }
}
