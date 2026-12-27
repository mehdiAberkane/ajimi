package app.ajimi

import android.content.Intent
import app.ajimi.data.OpenTarget
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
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

    @Test
    fun `the screens already open are kept`() {
        targets.forEach {
            assertEquals(0, OpenLink.intent(RuntimeEnvironment.getApplication(), it).flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
    }

    @Test
    fun `reopening the app from the recents does not ask again`() {
        val intent = OpenLink.intent(RuntimeEnvironment.getApplication(), OpenTarget.NewVisit)
        assertNull(OpenLink.read(intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
    }
}
