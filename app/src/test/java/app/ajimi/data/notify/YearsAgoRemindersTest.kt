package app.ajimi.data.notify

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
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

/** « Il y a un an, vous étiez chez X » (AJI-159). Données inventées. */
@RunWith(RobolectricTestRunner::class)
class YearsAgoRemindersTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val today = LocalDate.of(2026, 12, 29)

    @AfterTest
    fun close() = phone.close()

    private val manager = app.getSystemService(NotificationManager::class.java)

    private fun shown() = shadowOf(manager).allNotifications.map { it.extras.getCharSequence("android.text").toString() }

    @Test
    fun `a visit of the same day last year is recalled once, by day, unless switched off`() = runTest {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        phone.start()
        val lu = restaurants.save(null, RestaurantFields("Lu", "", "", "", null, emptyList(), "", ""))
        visits.save(null, lu, VisitFields(today.minusYears(1).toEpochDay(), null, ""))
        val reminders = YearsAgoReminders(app, phone.db)

        reminders.setEnabled(false)
        reminders.check(LocalTime.NOON, today)
        reminders.setEnabled(true)
        reminders.check(LocalTime.of(3, 0), today)
        reminders.check(LocalTime.NOON, today.plusDays(1))
        assertEquals(emptyList(), shown())

        reminders.check(LocalTime.NOON, today)
        assertEquals(listOf("Il y a un an, vous étiez chez Lu."), shown())
        manager.cancelAll()
        reminders.check(LocalTime.of(16, 0), today)
        assertEquals(emptyList(), shown(), "une seule fois par jour")
    }
}
