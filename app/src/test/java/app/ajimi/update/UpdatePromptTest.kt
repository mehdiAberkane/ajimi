package app.ajimi.update

import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** La mise à jour proposée au lancement (AJI-176). Un faux serveur. */
@RunWith(RobolectricTestRunner::class)
class UpdatePromptTest {
    private val context = RuntimeEnvironment.getApplication()
    private val monday = LocalDate.of(2026, 12, 28)

    /** Ce que répond GitHub ; `null` : pas de réseau. */
    private var answer: String? = manifest("0.2.0", 200)
    private var asked = 0

    private fun manifest(version: String, code: Int) = """{"version":"$version","versionCode":$code,"sha256":"${"a".repeat(64)}",""" +
        """"apkUrl":"${UpdateSource.APK_URL_PREFIX}v$version/ajimi-$version.apk"}"""

    private val http = object : UpdateHttp {
        override suspend fun getText(url: String, maxBytes: Long): String {
            asked++
            return answer ?: throw IOException("hors ligne")
        }

        override suspend fun download(url: String, destination: File, maxBytes: Long, onProgress: (Float) -> Unit) =
            error("rien ne se télécharge sans appui")
    }

    /** L'app qui se lance, avec cette version installée. */
    private fun launch(installed: Int = 100, published: Boolean = true) = UpdatePrompt(context, UpdateChecker(http, installed), published)

    private val UpdatePrompt.offered get() = offer.value?.version

    @Test
    fun `it is on by default and asks once a day`() = runTest {
        val app = launch()
        assertTrue(app.enabled.value)
        assertNull(app.offered)
        app.check(monday)
        app.check(monday)
        assertEquals("0.2.0" to 1, app.offered to asked)

        val again = launch()
        assertEquals("0.2.0", again.offered, "toujours proposée à un autre lancement du même jour")
        again.check(monday)
        assertEquals(1, asked)
        again.check(monday.plusDays(1))
        assertEquals(2, asked)
    }

    @Test
    fun `later hides this version until the next one`() = runTest {
        launch().run {
            check(monday)
            later()
            assertNull(offered)
            check(monday.plusDays(1))
            assertNull(offered)
        }
        assertNull(launch().offered)
        answer = manifest("0.3.0", 300)
        assertEquals("0.3.0", launch().apply { check(monday.plusDays(2)) }.offered)
    }

    @Test
    fun `offline it says nothing and tries again at the next launch`() = runTest {
        answer = null
        val app = launch()
        app.check(monday)
        assertNull(app.offered)
        answer = manifest("0.2.0", 200)
        app.check(monday)
        assertEquals("0.2.0", app.offered)
    }

    @Test
    fun `a malformed answer says nothing, and is not asked again that day`() = runTest {
        answer = "<html>"
        val app = launch()
        app.check(monday)
        app.check(monday)
        assertEquals(null to 1, app.offered to asked)
    }

    @Test
    fun `once installed, or withdrawn, it is no longer offered`() = runTest {
        launch().check(monday)
        assertNull(launch(installed = 200).offered)
        answer = manifest("0.1.0", 100)
        assertNull(launch().apply { check(monday.plusDays(1)) }.offered)
    }

    @Test
    fun `turned off, nothing is asked nor offered`() = runTest {
        val app = launch()
        app.check(monday)
        app.setEnabled(false)
        assertNull(app.offered)
        app.check(monday.plusDays(1))
        assertEquals(1, asked)
        assertNull(launch().offered)
        assertEquals(false, launch().enabled.value)
        app.setEnabled(true)
        assertEquals("0.2.0", app.offered)
    }

    @Test
    fun `a version built on a computer never asks by itself`() = runTest {
        launch(published = false).check(monday)
        assertEquals(0, asked)
    }
}
