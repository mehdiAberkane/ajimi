package app.ajimi.ui.screens

import app.ajimi.update.ApkInstaller
import app.ajimi.update.UpdateChecker
import app.ajimi.update.UpdateHttp
import app.ajimi.update.UpdatePrompt
import app.ajimi.update.UpdateSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** La mise à jour, du bouton jusqu'à l'installateur d'Android (AJI-151). Un faux serveur, un faux APK. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class UpdateViewModelTest {
    private val context = RuntimeEnvironment.getApplication()
    private val apk = "faux apk".encodeToByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val dir = Files.createTempDirectory("ajimi-maj").toFile()
    private val downloaded = AtomicBoolean()
    private val sessions get() = context.packageManager.packageInstaller.mySessions

    @BeforeTest
    fun main() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
    }

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        dir.deleteRecursively()
    }

    private fun screen(served: ByteArray? = apk, installed: Int = 100, online: Boolean = true): UpdateViewModel {
        val checker = UpdateChecker(
            object : UpdateHttp {
                override suspend fun getText(url: String, maxBytes: Long): String {
                    if (!online) throw IOException("hors ligne")
                    val address = "${UpdateSource.APK_URL_PREFIX}v0.2.0/ajimi-0.2.0.apk"
                    return """{"version":"0.2.0","versionCode":200,"sha256":"$sha","apkUrl":"$address","notes":"- nouveautés"}"""
                }

                override suspend fun download(url: String, destination: File, maxBytes: Long, onProgress: (Float) -> Unit) =
                    destination.writeBytes(served ?: throw IOException("coupure")).also { downloaded.set(true) }
            },
            installed,
        )
        return UpdateViewModel(checker, ApkInstaller(context), dir, UpdatePrompt(context, checker, published = true))
    }

    private suspend fun UpdateViewModel.offer() = check().let { state.filterIsInstance<UpdateUiState.Available>().first().manifest }

    private suspend fun UpdateViewModel.fails(reason: UpdateError) = state.first { it == UpdateUiState.Error(reason) }

    @Test
    fun `a newer version is offered, then handed to android`() = runTest {
        val screen = screen()
        val manifest = screen.offer()
        assertEquals("0.2.0", manifest.version)
        screen.install(manifest)
        // L'APK est effacé une fois remis à Android, depuis un fil de fond : attente en temps réel, et bornée.
        withContext(Dispatchers.Default) {
            withTimeout(30_000) { while (!downloaded.get() || dir.listFiles()!!.isNotEmpty()) delay(20) }
        }
        assertEquals(context.packageName, sessions.single().appPackageName)
    }

    @Test
    fun `up to date, or offline, nothing is offered`() = runTest {
        screen(installed = 200).run {
            check()
            state.first { it == UpdateUiState.UpToDate }
        }
        screen(online = false).run {
            check()
            fails(UpdateError.NETWORK)
        }
    }

    @Test
    fun `without the permission, nothing is downloaded`() = runTest {
        val screen = screen()
        val manifest = screen.offer()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        screen.install(manifest)
        assertEquals(UpdateUiState.NeedsPermission, screen.state.value)
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test
    fun `a cut download or another file never reaches the installer`() = runTest {
        screen(served = null).run {
            install(offer())
            fails(UpdateError.NETWORK)
        }
        screen(served = "autre chose".encodeToByteArray()).run {
            install(offer())
            fails(UpdateError.CHECKSUM)
        }
        assertEquals(emptyList(), sessions)
        assertEquals(0, dir.listFiles()!!.size)
    }
}
