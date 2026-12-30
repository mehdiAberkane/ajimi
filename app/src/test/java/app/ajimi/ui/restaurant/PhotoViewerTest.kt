package app.ajimi.ui.restaurant

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.IntSize
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

/** Les gestes de la photo en grand (AJI-159) : agrandir, puis passer à la suivante. */
@RunWith(RobolectricTestRunner::class)
class PhotoViewerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var asked: String? = null

    private fun open() = compose.setContent {
        PhotoViewer(
            listOf(ViewedPhoto("a", "0".repeat(64)), ViewedPhoto("b", "1".repeat(64))),
            first = "a",
            title = "Chez Lu",
            actionLabel = "Voir la visite",
            onAction = { asked = it },
            onDismiss = {},
        )
    }

    private fun page() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))

    private fun shows(position: String) = compose.onAllNodesWithText("Chez Lu · $position").assertCountEquals(1)

    @Test
    fun `a swipe shows the next photo of the visit, and the button is about it`() {
        open()
        shows("1 sur 2")
        page().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        shows("2 sur 2")
        compose.onNodeWithText("Voir la visite").performClick()
        assertEquals("b", asked)
    }

    @Test
    fun `an enlarged photo moves under the finger instead of giving way to the next`() {
        open()
        page().performTouchInput { doubleClick() }
        page().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        shows("1 sur 2")
        page().performTouchInput { doubleClick() }
        page().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        shows("2 sur 2")
    }

    @Test
    fun `two fingers enlarge the photo`() {
        open()
        page().performTouchInput {
            pinch(
                center + Offset(-10f, 0f),
                center + Offset(-80f, 0f),
                center + Offset(10f, 0f),
                center + Offset(80f, 0f),
            )
        }
        page().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        shows("1 sur 2")
    }

    @Test
    fun `the enlarged photo stays inside the screen`() {
        val size = IntSize(1000, 2000)
        assertEquals(Offset(500f, -1000f), keptInside(Offset(900f, -5000f), 2f, size))
        assertEquals(Offset.Zero, keptInside(Offset(900f, 10f), 1f, size))
    }
}
