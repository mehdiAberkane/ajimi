package app.ajimi.data.achievement

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import app.ajimi.OpenLink
import app.ajimi.R
import app.ajimi.data.OpenTarget
import app.ajimi.data.outing.OutingReminderWorker
import app.ajimi.domain.achievement.Achievement
import app.ajimi.domain.achievement.NewAchievements
import app.ajimi.domain.achievement.Progress
import app.ajimi.ui.achievement.goal
import app.ajimi.ui.achievement.titleRes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Annonce les nouveaux succès du carnet et les miens, qu'ils viennent d'ici ou d'une synchro.
 * Les succès déjà vus et le réglage restent sur ce téléphone.
 */
@Singleton
class AchievementNotifier @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val achievements: AchievementRepository,
) {
    private val prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val mutableEnabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    private val started = AtomicBoolean(false)

    // Une erreur imprévue coûte une annonce, pas le démarrage de l'app.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    /** Le réglage « Nouveaux succès » de ce téléphone. */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, value) }
        mutableEnabled.value = value
    }

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            // Les tables ne sont relues qu'une fois le calme revenu (AJI-91) : une synchro de 200 entrées, un import,
            // ne coûtent qu'un calcul, à la fin.
            achievements.changes().debounce(SETTLE_MILLIS).collectLatest {
                val progress = achievements.observe().first()
                val me = progress.me ?: return@collectLatest
                check(me.id, progress.notebook + me.progress)
            }
        }
    }

    private fun check(memberId: String, progress: List<Progress>) {
        val key = KEY_KNOWN + memberId
        val known = prefs.getStringSet(key, null)
        val result = NewAchievements.of(progress, known)
        // Retenus même sans annonce : réactiver le réglage ne doit pas tout annoncer d'un coup.
        if (result.known != known) prefs.edit { putStringSet(key, result.known) }
        if (result.announce.isNotEmpty() && enabled.value && OutingReminderWorker.canNotify(context)) show(result.announce)
    }

    private fun show(list: List<Achievement>) {
        val res = context.resources
        val lines = list.map {
            context.getString(R.string.achievement_line, context.getString(it.trophy.titleRes), it.trophy.goal(res, it.level))
        }
        val single = list.singleOrNull()
        val title = if (single != null) {
            context.getString(R.string.achievement_new, context.getString(single.trophy.titleRes))
        } else {
            res.getQuantityString(R.plurals.achievement_new_many, list.size, list.size)
        }
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.achievements_title), NotificationManager.IMPORTANCE_LOW)
            .apply { description = context.getString(R.string.achievement_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_trophy)
            .setContentTitle(title)
            .setContentText(single?.let { it.trophy.goal(res, it.level) } ?: lines.joinToString(" · "))
            .apply { if (single == null) setStyle(NotificationCompat.InboxStyle().also { inbox -> lines.forEach(inbox::addLine) }) }
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(OpenLink.pending(context, OpenTarget.Achievements))
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission") // Vérifiée par canNotify.
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private companion object {
        const val KEY_ENABLED = "achievements"
        const val KEY_KNOWN = "achievements_known_"
        const val CHANNEL = "achievements"
        const val NOTIFICATION_ID = 3
        const val SETTLE_MILLIS = 3_000L
    }
}
