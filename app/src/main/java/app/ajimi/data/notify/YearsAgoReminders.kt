package app.ajimi.data.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import app.ajimi.OpenLink
import app.ajimi.R
import app.ajimi.data.OpenTarget
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.outing.OutingReminderWorker
import app.ajimi.domain.notify.PastVisit
import app.ajimi.domain.notify.YearsAgo
import app.ajimi.domain.notify.YearsAgoReminder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * « Il y a un an, vous étiez chez X » (AJI-159) : calculé sur le téléphone, au plus un par jour, en journée.
 * Le réglage reste sur ce téléphone. Passe avec [LongTimeReminders.Worker].
 */
@Singleton
class YearsAgoReminders @Inject constructor(@param:ApplicationContext private val context: Context, private val db: AjimiDatabase) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val mutableEnabled = MutableStateFlow(prefs.getBoolean(ENABLED, true))

    /** Le réglage « Souvenirs du jour » de ce téléphone. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(ENABLED, value) }
        mutableEnabled.value = value
    }

    suspend fun check(now: LocalTime = LocalTime.now(), today: LocalDate = LocalDate.now()) {
        if (!enabled.value || now !in LongTimeReminders.DAY_START..LongTimeReminders.DAY_END) return
        if (!OutingReminderWorker.canNotify(context) || prefs.getLong(LAST, -1) == today.toEpochDay()) return
        val scores = db.visitDao().observeAllVisitRatings().first().groupBy({ it.targetId }, { it.score })
        val visits = db.visitDao().observeAllForStats().first().map {
            PastVisit(it.restaurantId, it.restaurantName, it.dateEpochDay, scores[it.visitId]?.average())
        }
        val reminder = YearsAgo.pick(visits, today) ?: return
        show(reminder)
        prefs.edit { putLong(LAST, today.toEpochDay()) }
    }

    private fun show(reminder: YearsAgoReminder) {
        val text = context.resources.getQuantityString(R.plurals.years_ago, reminder.years, reminder.years, reminder.name)
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.years_ago_setting), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.years_ago_explain) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_notebook)
            .setContentTitle(context.getString(R.string.years_ago_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(OpenLink.pending(context, OpenTarget.Restaurant(reminder.restaurantId)))
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(TAG, 0, notification)
    }

    private companion object {
        const val ENABLED = "years_ago"
        const val LAST = "years_ago_last_day"
        const val CHANNEL = "years-ago"
        const val TAG = "years-ago"
    }
}
