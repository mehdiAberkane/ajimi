package app.ajimi.data.outing

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import app.ajimi.data.OutingRepository
import app.ajimi.data.local.OutingRow
import app.ajimi.domain.outing.OutingTime
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Un rappel à poser : quand, et ce que dira la notification. */
internal data class PlannedReminder(
    val outingId: String,
    val at: Instant,
    val name: String,
    val dateEpochDay: Long,
    val minuteOfDay: Int,
    /** Un resto du carnet est choisi. */
    val hasPlace: Boolean,
)

internal fun plannedReminders(rows: List<OutingRow>, zone: ZoneId, now: Instant): List<PlannedReminder> = rows.mapNotNull { row ->
    val outing = row.outing
    // Une ligne illisible ne doit pas empêcher les autres rappels, ni faire planter le démarrage.
    val at = runCatching {
        OutingTime.reminderAt(outing.dateEpochDay, outing.minuteOfDay, outing.reminderMinutes, zone, now)
    }.getOrNull() ?: return@mapNotNull null
    PlannedReminder(
        outing.id,
        at,
        row.restaurantName?.takeIf { it.isNotBlank() } ?: outing.title,
        outing.dateEpochDay,
        outing.minuteOfDay,
        hasPlace = row.restaurantName != null,
    )
}

/**
 * Tient les rappels des sorties à jour sur ce téléphone, qu'elles viennent d'ici ou des autres membres :
 * à chaque changement des sorties à venir, les rappels sont reposés (WorkManager les garde après un redémarrage).
 */
@Singleton
class OutingReminders @Inject constructor(@param:ApplicationContext private val context: Context, private val outings: OutingRepository) {
    private val started = AtomicBoolean(false)

    // Une erreur imprévue laisse les rappels tels qu'ils étaient, au lieu de faire planter l'app au démarrage.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            // La veille : un rappel « la veille » d'une sortie de demain est encore à venir.
            outings.observeFrom(LocalDate.now().minusDays(1)).collectLatest { rows ->
                schedule(plannedReminders(rows, ZoneId.systemDefault(), Instant.now()))
            }
        }
    }

    private fun schedule(reminders: List<PlannedReminder>) {
        val work = WorkManager.getInstance(context)
        work.cancelAllWorkByTag(TAG)
        val now = Instant.now()
        for (reminder in reminders) {
            val request = OneTimeWorkRequestBuilder<OutingReminderWorker>()
                .setInitialDelay(Duration.between(now, reminder.at).toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(
                    Data.Builder()
                        .putString(OutingReminderWorker.KEY_ID, reminder.outingId)
                        .putString(OutingReminderWorker.KEY_NAME, reminder.name)
                        .putLong(OutingReminderWorker.KEY_DAY, reminder.dateEpochDay)
                        .putInt(OutingReminderWorker.KEY_MINUTE, reminder.minuteOfDay)
                        .putBoolean(OutingReminderWorker.KEY_HAS_PLACE, reminder.hasPlace)
                        .build(),
                )
                .addTag(TAG)
                .build()
            work.enqueueUniqueWork(TAG + ":" + reminder.outingId, ExistingWorkPolicy.REPLACE, request)
        }
    }

    private companion object {
        const val TAG = "outing-reminder"
    }
}
