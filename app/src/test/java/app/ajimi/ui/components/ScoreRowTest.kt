package app.ajimi.ui.components

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import kotlin.test.Test
import kotlin.test.assertTrue

/** Des notes faciles à toucher et à entendre (AJI-133). */
@RunWith(RobolectricTestRunner::class)
class ScoreRowTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** Une activité vide, que le manifeste de l'app n'a pas. */
    private val emptyActivity = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = ApplicationProvider.getApplicationContext<Application>()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(emptyActivity).around(compose)

    @Test
    fun `every score is at least 48 dp wide and high, even on a small phone`() {
        // Un écran de 320 dp, moins les marges de la fiche et de la visite.
        compose.setContent { Box(Modifier.width(264.dp)) { ScoreRow("Ta note", selected = null, onSelect = {}) } }
        (1..10).forEach { score ->
            val bounds = compose.onNodeWithContentDescription("$score sur 10").getUnclippedBoundsInRoot()
            assertTrue(bounds.width >= 48.dp && bounds.height >= 48.dp, "$score : ${bounds.width} × ${bounds.height}")
        }
    }

    @Test
    fun `a score is chosen in one tap, then removed by another, and the group says what is rated`() {
        compose.setContent {
            var score by remember { mutableStateOf<Int?>(null) }
            ScoreRow("Cuisine", score, { score = it })
        }
        compose.onNodeWithContentDescription("Cuisine").assertExists()
        val eight = compose.onNodeWithContentDescription("8 sur 10")
        eight.assertIsNotSelected().performClick()
        eight.assertIsSelected()
        compose.onNodeWithContentDescription("7 sur 10").assertIsNotSelected()
        eight.performClick()
        eight.assertIsNotSelected()
    }
}
