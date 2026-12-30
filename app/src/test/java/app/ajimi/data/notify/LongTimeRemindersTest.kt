package app.ajimi.data.notify

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.domain.hours.Closure
import app.ajimi.domain.journal.UuidV7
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

/** Une visite importée sans date n'est pas une visite de 1970 (AJI-138). Données inventées. */
@RunWith(RobolectricTestRunner::class)
class LongTimeRemindersTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val today = LocalDate.of(2026, 12, 9)

    @AfterTest
    fun close() = phone.close()

    private fun shown() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
        .map { it.extras.getCharSequence("android.text").toString() }

    @Test
    fun `a loved restaurant visited on an unknown day is not reminded, until a visit is dated`() = runTest {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        phone.start()
        val lu = restaurants.save(null, RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", ""))
        visits.rate(visits.save(null, lu, VisitFields(VisitDate.UNKNOWN, null, "")), 9)
        val reminders = LongTimeReminders(app, phone.db)

        reminders.check(LocalTime.NOON, today)
        assertEquals(emptyList(), shown())

        visits.save(null, lu, VisitFields(today.minusMonths(5).toEpochDay(), null, ""))
        reminders.check(LocalTime.NOON, today)
        assertEquals(listOf("Ça fait 5 mois que vous n'êtes pas retournés chez Chez Lu (9/10)."), shown())
    }

    /** AJI-97 */
    @Test
    fun `a restaurant on holiday is reminded only once it is open again`() = runTest {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        phone.start()
        val closed = Closure(today.minusDays(3), today)
        val fields = RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", "", closures = listOf(closed.wire))
        val lu = restaurants.save(null, fields)
        visits.rate(visits.save(null, lu, VisitFields(today.minusMonths(5).toEpochDay(), null, "")), 9)
        val reminders = LongTimeReminders(app, phone.db)
        reminders.check(LocalTime.NOON, today)
        assertEquals(emptyList(), shown())
        reminders.check(LocalTime.NOON, today.plusDays(1))
        assertEquals(1, shown().size)
    }

    /** AJI-175 : l'année seule compte depuis sa fin, pour ne pas prévenir trop tôt. */
    @Test
    fun `a visit with only its year is reminded three months after that year`() = runTest {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        phone.start()
        val lu = restaurants.save(null, RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", ""))
        visits.rate(visits.save(null, lu, VisitFields(VisitDate.UNKNOWN, null, "", year = 2026)), 9)
        val reminders = LongTimeReminders(app, phone.db)
        listOf(today, LocalDate.of(2027, 3, 30)).forEach { reminders.check(LocalTime.NOON, it) }
        assertEquals(emptyList(), shown())
        reminders.check(LocalTime.NOON, LocalDate.of(2027, 3, 31))
        assertEquals(1, shown().size)
    }
}
