package app.ajimi

import android.content.ComponentName
import android.content.Intent
import app.ajimi.data.OpenTarget
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class OpenLinkTest {
    private val targets = listOf(
        OpenTarget.Tonight, OpenTarget.Calendar, OpenTarget.Achievements, OpenTarget.Nearby, OpenTarget.AddRestaurant, OpenTarget.NewVisit,
        OpenTarget.Restaurant("r"), OpenTarget.Outing("o"), OpenTarget.OutingPlace("o"), OpenTarget.OutingVisit("o"),
    )

    @Test
    fun `every target comes back as it was asked`() {
        targets.forEach { assertEquals(it, OpenLink.read(OpenLink.intent(RuntimeEnvironment.getApplication(), it))) }
    }

    /** AJI-127 */
    @Test
    fun `only the app and the system can ask for a screen`() {
        val context = RuntimeEnvironment.getApplication()
        val door = context.packageManager.getActivityInfo(ComponentName(context, OpenActivity::class.java), 0)
        assertFalse(door.exported)
        targets.forEach { assertEquals(OpenActivity::class.java.name, OpenLink.intent(context, it).component!!.className) }
    }

    @Test
    fun `reopening the app from the recents does not ask again`() {
        val intent = OpenLink.intent(RuntimeEnvironment.getApplication(), OpenTarget.NewVisit)
        assertNull(OpenLink.read(intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }
}
