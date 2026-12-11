package app.ajimi.data.outing

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.ajimi.R
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.outing.OutingTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Affiche le rappel d'une sortie. Sans l'autorisation des notifications, ne fait rien. */
class OutingReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!canNotify(context)) return Result.success()
        val id = inputData.getString(KEY_ID) ?: return Result.success()
        val name = inputData.getString(KEY_NAME).orEmpty()
        val day = inputData.getLong(KEY_DAY, LocalDate.now().toEpochDay())
        val time = OutingTime.time(inputData.getInt(KEY_MINUTE, 0)).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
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
        createChannel(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, id.hashCode(), it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_outing)
            .setContentTitle(name.ifBlank { context.getString(R.string.outing_untitled) })
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(id.hashCode(), notification)
        return Result.success()
    }

    companion object {
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_DAY = "day"
        const val KEY_MINUTE = "minute"
        const val CHANNEL = "outings"

        fun canNotify(context: Context): Boolean =
            (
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
