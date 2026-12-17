package app.ajimi.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.provider.Settings
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ApkInstallerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val installer = ApkInstaller(context)
    private val sessions get() = context.packageManager.packageInstaller.mySessions

    private fun answer(status: Int, extras: Intent.() -> Unit = {}): InstallStatus {
        InstallResultReceiver().onReceive(context as Context, Intent().putExtra(PackageInstaller.EXTRA_STATUS, status).apply(extras))
        return InstallEvents.status.value
    }

    @Test
    fun `the user must allow installs, for this app`() {
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        assertFalse(installer.canInstall())
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        assertTrue(installer.canInstall())
        val settings = installer.permissionSettingsIntent()
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settings.action)
        assertEquals("package:${context.packageName}", settings.dataString)
    }

    @Test
    fun `the apk goes to a session for this app only, and the download is erased`() = runTest {
        val apk = File.createTempFile("ajimi", ".apk").apply { writeBytes(ByteArray(1000)) }
        installer.install(apk)
        assertEquals(context.packageName, sessions.single().appPackageName)
        assertFalse(apk.exists())
    }

    @Test
    fun `a failed copy leaves no session behind`() = runTest {
        assertFails { installer.install(File("absent.apk")) }
        assertEquals(emptyList(), sessions)
    }

    @Test
    fun `android's answer reaches the screen`() {
        val confirm = Intent("confirmer")
        assertEquals(
            InstallStatus.WaitingForUser,
            answer(PackageInstaller.STATUS_PENDING_USER_ACTION) { putExtra(Intent.EXTRA_INTENT, confirm) },
        )
        val started = shadowOf(context).nextStartedActivity
        assertEquals("confirmer", started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        assertEquals(InstallStatus.Failed(null), answer(PackageInstaller.STATUS_PENDING_USER_ACTION))
        assertNull(shadowOf(context).nextStartedActivity)
        assertEquals(
            InstallStatus.Failed("signature différente"),
            answer(PackageInstaller.STATUS_FAILURE_CONFLICT) { putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, "signature différente") },
        )
        assertEquals(InstallStatus.Failed("Erreur 1"), answer(PackageInstaller.STATUS_FAILURE))
        assertEquals(InstallStatus.Idle, answer(PackageInstaller.STATUS_SUCCESS))
    }
}
