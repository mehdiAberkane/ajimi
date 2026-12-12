package app.ajimi.data.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import app.ajimi.OpenLink
import app.ajimi.R
import app.ajimi.data.OpenTarget
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.outing.OutingReminderWorker
import app.ajimi.data.sync.SyncReport
import app.ajimi.domain.notify.NotebookChanges
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Prévient quand d'autres membres ajoutent ou modifient des fiches, après une synchro.
 * Rien à la première lecture du dossier (tout le carnet arrive d'un coup), ni sans l'autorisation des
 * notifications, ni si l'utilisateur l'a coupé dans les réglages.
 */
@Singleton
class ChangeNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AjimiDatabase,
) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val mutableEnabled = MutableStateFlow(prefs.getBoolean(KEY_CHANGES, true))

    /** Le réglage « Prévenir des changements » de ce téléphone. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_CHANGES, value) }
        mutableEnabled.value = value
    }

    suspend fun notify(report: SyncReport, me: String?) {
        if (report.firstPull || !enabled.value || !OutingReminderWorker.canNotify(context)) return
        val changes = NotebookChanges.of(report.changes, me)
        if (changes.isEmpty) return

        val entities = db.entityDao()
        suspend fun names(ids: List<String>): String {
            val known = ids.take(NAMES_SHOWN).mapNotNull { entities.restaurant(it)?.name?.takeIf(String::isNotBlank) }
            return known.joinToString() + if (ids.size > known.size) "…" else ""
        }
        val authors = changes.authors.mapNotNull { entities.member(it)?.name?.takeIf(String::isNotBlank) }
        val title = authors.singleOrNull()?.let { context.getString(R.string.notify_changes_by, it) }
            ?: context.getString(R.string.notify_changes)
        val res = context.resources
        val lines = buildList {
            if (changes.added.isNotEmpty()) {
                add(res.getQuantityString(R.plurals.notify_added, changes.added.size, changes.added.size, names(changes.added)))
            }
            if (changes.changed.isNotEmpty()) {
                add(res.getQuantityString(R.plurals.notify_changed, changes.changed.size, changes.changed.size, names(changes.changed)))
            }
        }

        createChannel()
        // Une seule fiche : on l'ouvre. Plusieurs : l'appli, sans choisir à la place de l'utilisateur.
        val open = changes.onlyRestaurant?.let { OpenLink.pending(context, OpenTarget.Restaurant(it)) }
            ?: context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, NOTIFICATION_ID, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
        val style = NotificationCompat.InboxStyle().also { inbox -> lines.forEach(inbox::addLine) }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_notebook)
            .setContentTitle(title)
            .setContentText(lines.joinToString(" · "))
            .setStyle(style)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.notify_channel), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.notify_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private companion object {
        const val KEY_CHANGES = "changes"
        const val CHANNEL = "notebook-changes"
        const val NOTIFICATION_ID = 1
        const val NAMES_SHOWN = 3
    }
}
