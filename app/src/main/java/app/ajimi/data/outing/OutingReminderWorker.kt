package app.ajimi.data.outing

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import app.ajimi.ExternalLink
import app.ajimi.OpenLink
import app.ajimi.R
import app.ajimi.data.OpenTarget
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.outing.OutingTime
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Affiche le rappel d'une sortie. Sans l'autorisation des notifications, ne fait rien. */
class OutingReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun database(): AjimiDatabase
    }

    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!canNotify(context)) return Result.success()
        val id = inputData.getString(KEY_ID) ?: return Result.success()
        createChannel(context)
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(id.hashCode(), notification(context, id, inputData, place(id)))
        if (reminderIds(context).any { it != id.hashCode() }) showSummary(context)
        return Result.success()
    }

    /** Le resto de la sortie, lu maintenant : son adresse a pu changer depuis que le rappel est posé. */
    private suspend fun place(outingId: String): RestaurantEntity? {
        if (!inputData.getBoolean(KEY_HAS_PLACE, false)) return null
        return try {
            val db = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).database()
            db.entityDao().outing(outingId)?.let { db.restaurantDao().get(it.restaurantId) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Le rappel compte plus que son bouton.
            null
        }
    }

    /**
     * Plusieurs rappels à la fois : Android les replie en une seule notification, qui n'ouvrirait que
     * l'appli. Avec notre propre résumé, la toucher ouvre l'agenda.
     */
    private fun showSummary(context: Context) {
        val summary = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_outing)
            .setContentTitle(context.getString(R.string.outing_channel))
            .setGroup(GROUP)
            .setGroupSummary(true)
            // Les rappels ont déjà sonné.
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setContentIntent(OpenLink.pending(context, OpenTarget.Calendar))
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(SUMMARY_TAG, SUMMARY_ID, summary)
    }

    companion object {
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_DAY = "day"
        const val KEY_MINUTE = "minute"
        const val KEY_HAS_PLACE = "place"
        const val CHANNEL = "outings"
        private const val GROUP = "outings"
        private const val SUMMARY_TAG = "outings-summary"
        private const val SUMMARY_ID = 0

        internal fun notification(context: Context, id: String, data: Data, place: RestaurantEntity?): Notification {
            val name = data.getString(KEY_NAME).orEmpty()
            val day = data.getLong(KEY_DAY, LocalDate.now().toEpochDay())
            val time = OutingTime.time(data.getInt(KEY_MINUTE, 0)).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
            val date = FieldBounds.day(day)
            val today = LocalDate.now()
            val text = when (date) {
                today -> context.getString(R.string.outing_reminder_today, time)
                today.plusDays(1) -> context.getString(R.string.outing_reminder_tomorrow, time)
                else -> context.getString(
                    R.string.outing_reminder_on,
                    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                    time,
                )
            }
            return NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_outing)
                .setContentTitle(name.ifBlank { context.getString(R.string.outing_untitled) })
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(OpenLink.pending(context, OpenTarget.OutingPlace(id)))
                .setAutoCancel(true)
                .setGroup(GROUP)
                .apply {
                    // Sans resto, toucher la notification ouvre déjà la sortie.
                    if (data.getBoolean(KEY_HAS_PLACE, false)) {
                        val outing = OpenLink.pending(context, OpenTarget.Outing(id), notification = id.hashCode())
                        addAction(0, context.getString(R.string.outing_open), outing)
                    }
                    // Le rappel reste affiché : l'heure sert encore en route.
                    place?.let { ExternalLink.directions(context, it) }?.let { addAction(0, context.getString(R.string.directions), it) }
                }
                .build()
        }

        /** Les rappels affichés, sans leur résumé. */
        private fun reminderIds(context: Context): List<Int> = context.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.notification.channelId == CHANNEL && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .map { it.id }

        /** Retire le rappel [id], et le résumé s'il n'en reste pas d'autre. */
        fun dismiss(context: Context, id: Int) {
            val manager = NotificationManagerCompat.from(context)
            manager.cancel(id)
            if (reminderIds(context).none { it != id }) manager.cancel(SUMMARY_TAG, SUMMARY_ID)
        }

        fun canNotify(context: Context): Boolean = (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) && NotificationManagerCompat.from(context).areNotificationsEnabled()

        private fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, context.getString(R.string.outing_channel), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.outing_channel_description) }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
