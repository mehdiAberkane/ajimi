package app.ajimi.ui.components

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Le QR d'invitation contient la clé du carnet : il ne doit pas pouvoir être capturé (AJI-86). */
@RunWith(RobolectricTestRunner::class)
class InviteDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun secure(flags: Int) = flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test
    fun `the screen and the dialog are protected while the invitation shows, and only then`() {
        var open by mutableStateOf(true)
        compose.setContent {
            if (open) InviteDialog("ajimi://inviter#cle-inventee", "Scannez ce code.", onDismiss = { open = false })
        }
        compose.waitForIdle()

        assertTrue(secure(compose.activity.window.attributes.flags), "l'écran derrière")
        assertTrue(secure(ShadowDialog.getLatestDialog().window!!.attributes.flags), "la fenêtre du dialogue")

        open = false
        compose.waitForIdle()
        assertFalse(secure(compose.activity.window.attributes.flags), "le reste de l'appli reste capturable")
    }
}
