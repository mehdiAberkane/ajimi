package app.ajimi.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Ce que l'installateur d'Android a répondu, lu par l'écran Réglages. */
sealed interface InstallStatus {
    data object Idle : InstallStatus
    data object WaitingForUser : InstallStatus
    data class Failed(val message: String?) : InstallStatus
}

object InstallEvents {
    private val mutable = MutableStateFlow<InstallStatus>(InstallStatus.Idle)
    val status: StateFlow<InstallStatus> = mutable.asStateFlow()
    internal fun emit(status: InstallStatus) {
        mutable.value = status
    }
}

/**
 * Installe un APK déjà vérifié via [PackageInstaller]. Android demande toujours confirmation à l'utilisateur,
 * et refuse de lui-même un APK signé avec une autre clé que celle de l'app installée.
 */
class ApkInstaller(private val context: Context) {

    /** Faux tant que l'utilisateur n'a pas autorisé Ajimi à installer des applis. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun permissionSettingsIntent(): Intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("ajimi.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, InstallResultReceiver::class.java)
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    intent,
                    // L'installateur ajoute son statut à l'intent : il doit rester modifiable (intent explicite).
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(sessionId)
            throw e
        } finally {
            apk.delete()
        }
    }
}

/** Reçoit la réponse de l'installateur : ouvre l'écran de confirmation d'Android, ou signale l'échec. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm != null) {
                    // Récepteur non exporté : seul l'installateur d'Android, par notre PendingIntent, y écrit cet intent.
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirm) // mobsf-ignore: android_kotlin_intent_redirection
                    InstallEvents.emit(InstallStatus.WaitingForUser)
                } else {
                    InstallEvents.emit(InstallStatus.Failed(null))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> InstallEvents.emit(InstallStatus.Idle)
            else -> InstallEvents.emit(
                InstallStatus.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Erreur $status"),
            )
        }
    }
}
