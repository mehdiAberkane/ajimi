package app.ajimi

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import app.ajimi.data.OpenTarget
import app.ajimi.data.outing.OutingReminderWorker

/** Ouvrir un écran précis de l'appli depuis une notification, un widget ou un raccourci de l'icône. */
object OpenLink {
    private const val ACTION_TONIGHT = "app.ajimi.action.TONIGHT"
    private const val ACTION_CALENDAR = "app.ajimi.action.CALENDAR"
    private const val ACTION_ACHIEVEMENTS = "app.ajimi.action.ACHIEVEMENTS"
    private const val ACTION_NEARBY = "app.ajimi.action.NEARBY"
    private const val ACTION_ADD_RESTAURANT = "app.ajimi.action.ADD_RESTAURANT"
    private const val ACTION_NEW_VISIT = "app.ajimi.action.NEW_VISIT"
    private const val ACTION_RESTAURANT = "app.ajimi.action.RESTAURANT"
    private const val ACTION_OUTING = "app.ajimi.action.OUTING"
    private const val ACTION_OUTING_PLACE = "app.ajimi.action.OUTING_PLACE"
    private const val ACTION_OUTING_VISIT = "app.ajimi.action.OUTING_VISIT"
    private const val EXTRA_ID = "id"
    private const val EXTRA_NOTIFICATION = "notification"
    private const val ID_MAX = 64

    /** @param notification l'id de la notification à retirer : un bouton, lui, ne la ferme pas tout seul. */
    fun pending(context: Context, target: OpenTarget, notification: Int? = null): PendingIntent {
        val intent = intent(context, target)
        notification?.let { intent.putExtra(EXTRA_NOTIFICATION, it) }
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Passe par [OpenActivity], que seule l'app et le système peuvent ouvrir. */
    fun intent(context: Context, target: OpenTarget): Intent {
        val (action, id) = when (target) {
            OpenTarget.Tonight -> ACTION_TONIGHT to null
            OpenTarget.Calendar -> ACTION_CALENDAR to null
            OpenTarget.Achievements -> ACTION_ACHIEVEMENTS to null
            OpenTarget.Nearby -> ACTION_NEARBY to null
            OpenTarget.AddRestaurant -> ACTION_ADD_RESTAURANT to null
            OpenTarget.NewVisit -> ACTION_NEW_VISIT to null
            is OpenTarget.Restaurant -> ACTION_RESTAURANT to target.id
            is OpenTarget.Outing -> ACTION_OUTING to target.id
            is OpenTarget.OutingPlace -> ACTION_OUTING_PLACE to target.id
            is OpenTarget.OutingVisit -> ACTION_OUTING_VISIT to target.id
        }
        val intent = Intent(context, OpenActivity::class.java)
            .setAction(action)
            // Android confond deux demandes qui ne diffèrent que par leurs extras : l'adresse les distingue.
            .setData("ajimi-open:$action/${id.orEmpty()}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        id?.let { intent.putExtra(EXTRA_ID, it) }
        return intent
    }

    /** Android rejoue l'intent d'origine quand on rouvre l'app depuis les récentes. */
    fun isReplayed(intent: Intent): Boolean = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

    /** L'écran demandé par [intent], ou `null`. Relancer l'appli depuis les récentes ne le rouvre pas. */
    fun read(intent: Intent): OpenTarget? {
        if (isReplayed(intent)) return null
        if (intent.action == ACTION_TONIGHT) return OpenTarget.Tonight
        if (intent.action == ACTION_CALENDAR) return OpenTarget.Calendar
        if (intent.action == ACTION_ACHIEVEMENTS) return OpenTarget.Achievements
        if (intent.action == ACTION_NEARBY) return OpenTarget.Nearby
        if (intent.action == ACTION_ADD_RESTAURANT) return OpenTarget.AddRestaurant
        if (intent.action == ACTION_NEW_VISIT) return OpenTarget.NewVisit
        val id = intent.getStringExtra(EXTRA_ID)?.takeIf { it.length <= ID_MAX } ?: return null
        return when (intent.action) {
            ACTION_RESTAURANT -> OpenTarget.Restaurant(id)
            ACTION_OUTING -> OpenTarget.Outing(id)
            ACTION_OUTING_PLACE -> OpenTarget.OutingPlace(id)
            ACTION_OUTING_VISIT -> OpenTarget.OutingVisit(id)
            else -> null
        }
    }

    fun dismissNotification(context: Context, intent: Intent) {
        if (intent.hasExtra(EXTRA_NOTIFICATION)) {
            OutingReminderWorker.dismiss(context, intent.getIntExtra(EXTRA_NOTIFICATION, 0))
        }
    }
}
