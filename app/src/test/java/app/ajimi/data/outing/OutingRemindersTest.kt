package app.ajimi.data.outing

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import app.ajimi.data.OutingRepository
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.outing.OutingFields
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.LocalDate
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Le changement de fuseau repose les rappels (AJI-139). */
@RunWith(RobolectricTestRunner::class)
class OutingRemindersTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val outings = OutingRepository(phone.db.outingDao(), phone.session)
    private val zone = TimeZone.getDefault()

    @AfterTest
    fun close() {
        TimeZone.setDefault(zone)
        phone.close()
    }

    /** L'heure du seul rappel posé, en millisecondes. */
    private fun posedAt() = context.getSharedPreferences("outing_reminders", Context.MODE_PRIVATE)
        .getStringSet("posed", null).orEmpty().single().substringAfter('\t').substringBefore('|').toLong()

    @Test
    fun `the reminder follows the phone's time zone`() = runTest {
        WorkManager.initialize(context, Configuration.Builder().build())
        phone.start()
        outings.save(null, OutingFields("", "Dîner", LocalDate.now().plusDays(5).toEpochDay(), 20 * 60, "", 180))
        val reminders = OutingReminders(context, outings)

        TimeZone.setDefault(TimeZone.getTimeZone("Africa/Abidjan")) // UTC, sans heure d'été
        reminders.refresh()
        val before = posedAt()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo")) // UTC+9
        reminders.refresh()
        assertEquals(Duration.ofHours(-9).toMillis(), posedAt() - before)
    }

    @Test
    fun `the time zone change reaches the app`() {
        val found = context.packageManager.queryBroadcastReceivers(
            Intent(Intent.ACTION_TIMEZONE_CHANGED).setPackage(context.packageName),
            0,
        )
        assertEquals(listOf(TimeZoneReceiver::class.java.name), found.map { it.activityInfo.name })
    }
}
