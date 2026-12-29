package app.ajimi.data.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.ajimi.OpenLink
import app.ajimi.R
import app.ajimi.data.OpenTarget
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.outing.OutingFollowUps
import app.ajimi.data.outing.OutingReminderWorker
import app.ajimi.domain.notify.LongTimeNoSee
import app.ajimi.domain.notify.LongTimeReminder
import app.ajimi.domain.notify.VisitedRestaurant
import app.ajimi.ui.components.Shown
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * « Ça fait 3 mois que vous n'êtes pas retournés chez X (9/10) » : calculé sur le téléphone, à partir du
 * carnet ; au plus un par semaine, en journée. Le réglage et les jours des rappels restent sur ce téléphone.
 */
@Singleton
class LongTimeReminders @Inject constructor(@param:ApplicationContext private val context: Context, private val db: AjimiDatabase) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val mutableEnabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))

    /** Le réglage « Rappels “ça fait longtemps” » de ce téléphone. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, value) }
        mutableEnabled.value = value
    }

    /** Montre un rappel s'il y a lieu. Rien la nuit, ni sans autorisation, ni si c'est coupé. */
    suspend fun check(now: LocalTime = LocalTime.now(), today: LocalDate = LocalDate.now()) {
        if (!enabled.value || now !in DAY_START..DAY_END || !OutingReminderWorker.canNotify(context)) return
        val restaurants = db.restaurantDao().observeSummaries().first().map {
            VisitedRestaurant(it.restaurant.id, it.restaurant.name, it.averageScore, it.lastVisitEpochDay, it.restaurant.isAvailable(today))
        }
        val planned = db.outingDao().observeFrom(today.toEpochDay()).first().map { it.outing.restaurantId }.toSet()
        val reminder = LongTimeNoSee.pick(restaurants, today, planned, remindedOn(), prefs.getLong(KEY_LAST, -1).takeIf { it >= 0 })
            ?: return
        show(reminder)
        val day = today.toEpochDay()
        val kept = remindedOn().filterValues { day - it < LongTimeNoSee.SAME_AGAIN_DAYS } + (reminder.id to day)
        prefs.edit {
            putLong(KEY_LAST, day)
            putStringSet(KEY_REMINDED, kept.map { (id, d) -> "$id|$d" }.toSet())
        }
    }

    private fun remindedOn(): Map<String, Long> = prefs.getStringSet(KEY_REMINDED, emptySet()).orEmpty().mapNotNull { entry ->
        val id = entry.substringBeforeLast('|')
        entry.substringAfterLast('|').toLongOrNull()?.let { id to it }
    }.toMap()

    private fun show(reminder: LongTimeReminder) {
        val res = context.resources
        val text = if (reminder.months >= 12) {
            val years = reminder.months / 12
            res.getQuantityString(R.plurals.long_time_years, years, years, reminder.name, Shown.score(reminder.average))
        } else {
            res.getQuantityString(
                R.plurals.long_time_months,
                reminder.months,
                reminder.months,
                reminder.name,
                Shown.score(reminder.average),
            )
        }
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.long_time_channel), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.long_time_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_notebook)
            .setContentTitle(context.getString(R.string.long_time_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(OpenLink.pending(context, OpenTarget.Restaurant(reminder.id)))
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    /** Passe quelques fois par jour ; [LongTimeReminders.check], [OutingFollowUps.check] et [YearsAgoReminders.check] décident s'il y a quelque chose à dire. */
    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        @EntryPoint
        @InstallIn(SingletonComponent::class)
        interface Deps {
            fun longTimeReminders(): LongTimeReminders
            fun outingFollowUps(): OutingFollowUps
            fun yearsAgoReminders(): YearsAgoReminders
        }

        override suspend fun doWork(): Result {
            val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
            deps.outingFollowUps().check()
            deps.longTimeReminders().check()
            deps.yearsAgoReminders().check()
            return Result.success()
        }
    }

    companion object {
        private const val KEY_ENABLED = "long_time"
        private const val KEY_LAST = "long_time_last_day"
        private const val KEY_REMINDED = "long_time_reminded"
        private const val CHANNEL = "long-time"
        private const val NOTIFICATION_ID = 2
        private const val WORK = "long-time"
        internal val DAY_START: LocalTime = LocalTime.of(10, 0)
        internal val DAY_END: LocalTime = LocalTime.of(20, 0)

        fun schedule(context: Context) {
            // Un rappel « ça fait longtemps » peut attendre : pas sur une batterie faible (AJI-49). UPDATE pour que les
            // téléphones déjà réglés prennent la contrainte.
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<Worker>(4, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                    .build(),
            )
        }
    }
}
