package app.ajimi

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.ajimi.data.OpenTarget
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ce que les autres applis, les notifications et les récentes peuvent demander à l'app (AJI-127). */
@RunWith(RobolectricTestRunner::class)
@Config(application = AjimiApplication::class)
class EntryPointsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @BeforeTest
    fun workManager() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    }

    private fun main(action: String) = Intent(context, MainActivity::class.java).setAction(action)

    private fun share() = main(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Chez Lu https://chezlu.fr")

    @Test
    fun `a share is taken once, not again from the recents`() {
        ActivityScenario.launch<MainActivity>(share()).use { it.onActivity { a -> assertEquals("Chez Lu", a.shareInbox.consume()?.name) } }
        ActivityScenario.launch<MainActivity>(share().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)).use {
            it.onActivity { a -> assertNull(a.shareInbox.consume()) }
        }
    }

    @Test
    fun `another app cannot ask for a screen through the main door`() {
        val forged = main("app.ajimi.action.OUTING").setData("ajimi-open:x".toUri()).putExtra("id", "o").putExtra("notification", 3)
        ActivityScenario.launch<MainActivity>(forged).use { it.onActivity { a -> assertNull(a.openInbox.target.value) } }
    }

    @Test
    fun `the inner door notes the screen, then opens the app`() {
        val door = Robolectric.buildActivity(OpenActivity::class.java, OpenLink.intent(context, OpenTarget.Outing("o"))).create().get()
        assertTrue(door.isFinishing)
        assertEquals(MainActivity::class.java.name, shadowOf(door).nextStartedActivity.component!!.className)
        ActivityScenario.launch<MainActivity>(main(Intent.ACTION_MAIN)).use {
            it.onActivity { a -> assertEquals(OpenTarget.Outing("o"), a.openInbox.target.value) }
        }
    }
}
