package app.ajimi.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.ajimi.update.ApkInstaller
import app.ajimi.update.UpdateChecker
import app.ajimi.update.UpdateHttp
import app.ajimi.update.UpdatePrompt
import app.ajimi.update.UpdateSource
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

/** Le bandeau « Version X disponible » (AJI-176). */
@RunWith(RobolectricTestRunner::class)
class UpdateBannerTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private var downloads = 0
    private var visible by mutableStateOf(true)

    private val http = object : UpdateHttp {
        override suspend fun getText(url: String, maxBytes: Long) =
            """{"version":"0.2.0","versionCode":200,"sha256":"${"a".repeat(64)}",""" +
                """"apkUrl":"${UpdateSource.APK_URL_PREFIX}v0.2.0/ajimi-0.2.0.apk"}"""

        override suspend fun download(url: String, destination: File, maxBytes: Long, onProgress: (Float) -> Unit) {
            downloads++
            throw IOException("coupure")
        }
    }

    private fun show() {
        val checker = UpdateChecker(http, 100)
        val viewModel = UpdateViewModel(checker, ApkInstaller(context), context.cacheDir, UpdatePrompt(context, checker, published = true))
        compose.setContent { UpdateBanner(visible, viewModel) }
        compose.waitForIdle()
    }

    @Test
    fun `the new version is offered, and later hides it`() {
        show()
        compose.onNodeWithText("Version 0.2.0 disponible").assertIsDisplayed()
        visible = false
        compose.onNodeWithText("Version 0.2.0 disponible").assertDoesNotExist()
        visible = true
        compose.onNodeWithText("Plus tard").performClick()
        compose.onNodeWithText("Version 0.2.0 disponible").assertDoesNotExist()
        assertEquals(0, downloads)
    }

    @Test
    fun `nothing is downloaded before install is pressed and allowed`() {
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        show()
        assertEquals(0, downloads)
        compose.onNodeWithText("Installer").performClick()
        compose.onNodeWithText("Ouvrir l'autorisation").assertIsDisplayed()
        assertEquals(0, downloads)

        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        compose.onNodeWithText("Installer").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Impossible de joindre GitHub. Réessaie plus tard.").assertIsDisplayed()
        assertEquals(1, downloads)
    }
}
