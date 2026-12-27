package app.ajimi.data.outing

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
import app.ajimi.domain.outing.OutingFollowUp
import app.ajimi.domain.outing.PastOuting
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
 * « C'était comment ? » (AJI-96) : le lendemain d'une sortie dans un resto du carnet, une notification ouvre la visite déjà
 * remplie. Calculé sur le téléphone au moment de la montrer : une sortie annulée, ou déjà notée, ne demande rien.
 */
@Singleton
class OutingFollowUps @Inject constructor(@param:ApplicationContext private val context: Context, private val db: AjimiDatabase) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val mutableEnabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))

    /** Le réglage « C'était comment ? » de ce téléphone. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, value) }
        mutableEnabled.value = value
    }

    /** Demande ce qui reste à noter. Rien la nuit, ni sans autorisation, ni si c'est coupé. */
    suspend fun check(now: LocalTime = LocalTime.now(), today: LocalDate = LocalDate.now()) {
        if (!enabled.value || now !in DAY_START..DAY_END || !OutingReminderWorker.canNotify(context)) return
        val day = today.toEpochDay()
        val rows = db.outingDao().observeBetween(day - OutingFollowUp.DAYS, day - 1).first()
        // Sans resto, ou s'il a été supprimé, il n'y a pas de visite à remplir.
        val names = rows.mapNotNull { row -> row.restaurantName?.let { row.outing.id to it } }.toMap()
        val outings = rows.filter { it.outing.id in names }.map { PastOuting(it.outing.id, it.outing.restaurantId, it.outing.dateEpochDay) }
        if (outings.isEmpty()) return
        val visits = outings.map { it.restaurantId }.distinct()
            .mapNotNull { id -> db.visitDao().lastVisitDay(id)?.let { id to it } }.toMap()
        val asked = asked()
        val toAsk = OutingFollowUp.toAsk(outings, day, visits, asked)
        if (toAsk.isEmpty()) return
        toAsk.forEach { show(it, names.getValue(it.id)) }
        val kept = asked.filterValues { it >= day - KEPT_DAYS } + toAsk.associate { it.id to it.dateEpochDay }
        prefs.edit { putStringSet(KEY_ASKED, kept.map { (id, d) -> "$id|$d" }.toSet()) }
    }

    private fun asked(): Map<String, Long> = prefs.getStringSet(KEY_ASKED, emptySet()).orEmpty().mapNotNull { entry ->
        entry.substringAfterLast('|').toLongOrNull()?.let { entry.substringBeforeLast('|') to it }
    }.toMap()

    private fun show(outing: PastOuting, name: String) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.follow_up_title), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.follow_up_explain) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_outing)
            .setContentTitle(context.getString(R.string.follow_up_title))
            .setContentText(context.getString(R.string.follow_up_text, name))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(OpenLink.pending(context, OpenTarget.OutingVisit(outing.id)))
            .setAutoCancel(true)
            .build()
        // Le rappel de la veille, resté affiché, n'a plus d'objet.
        OutingReminderWorker.dismiss(context, outing.id.hashCode())
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(TAG, outing.id.hashCode(), notification)
    }

    private companion object {
        const val KEY_ENABLED = "follow_up"
        const val KEY_ASKED = "follow_up_asked"
        const val CHANNEL = "follow-up"
        const val TAG = "follow-up"
        const val KEPT_DAYS = 7
        val DAY_START: LocalTime = LocalTime.of(10, 0)
        val DAY_END: LocalTime = LocalTime.of(20, 0)
    }
}
