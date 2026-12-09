package app.ajimi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import app.ajimi.MainActivity
import app.ajimi.R
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.Tonight
import app.ajimi.domain.tonight.TonightFilter
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Widget « Ce soir ? » : propose un resto du carnet au hasard, parmi ceux qui ne sont pas fermés à cette
 * heure. « Un autre » tire à nouveau ; toucher le resto ouvre sa fiche, toucher le titre ouvre « Ce soir ? ».
 * Tout est lu sur le téléphone ; le widget n'affiche que le nom, la cuisine, le quartier et la note.
 */
class TonightWidget : AppWidgetProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun database(): AjimiDatabase
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_ANOTHER) refresh(context)
    }

    private fun refresh(context: Context) {
        val pending = goAsync()
        scope.launch {
            try {
                update(context)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun update(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, TonightWidget::class.java))
        if (ids.isEmpty()) return
        val db = EntryPointAccessors.fromApplication(context, Deps::class.java).database()
        val candidates = runCatching { db.restaurantDao().observeSummaries().first() }.getOrDefault(emptyList()).map { s ->
            val r = s.restaurant
            Candidate(r.id, r.name, r.district, r.cuisine, r.priceLevel, s.visitCount, s.averageScore, hours = OpeningHours.parse(r.openingHours))
        }.filter { it.name.isNotBlank() }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pick = Tonight.pick(Tonight.filter(candidates, TonightFilter(openNow = true)), prefs.getString(KEY_LAST, null))
        prefs.edit { putString(KEY_LAST, pick?.id) }

        val views = RemoteViews(context.packageName, R.layout.widget_tonight)
        if (pick == null) {
            views.setTextViewText(R.id.widget_name, context.getString(R.string.widget_empty))
            views.setTextViewText(R.id.widget_details, context.getString(R.string.widget_empty_details))
            views.setViewVisibility(R.id.widget_details, View.VISIBLE)
        } else {
            views.setTextViewText(R.id.widget_name, pick.name)
            val score = pick.average?.let { context.getString(R.string.average_out_of_ten, Ranking.format(it)) }
            val toTry = context.getString(R.string.widget_to_try).takeIf { pick.visitCount == 0 }
            val details = listOfNotNull(pick.cuisine, pick.district, score ?: toTry).filter(String::isNotBlank).joinToString(" · ")
            views.setTextViewText(R.id.widget_details, details)
            views.setViewVisibility(R.id.widget_details, if (details.isEmpty()) View.GONE else View.VISIBLE)
        }
        val tonight = open(context, ACTION_TONIGHT, null, REQUEST_TONIGHT)
        views.setOnClickPendingIntent(R.id.widget_title, tonight)
        views.setOnClickPendingIntent(R.id.widget_pick, pick?.let { open(context, ACTION_RESTAURANT, it.id, REQUEST_RESTAURANT) } ?: tonight)
        val another = Intent(context, TonightWidget::class.java).setAction(ACTION_ANOTHER)
        views.setOnClickPendingIntent(
            R.id.widget_another,
            PendingIntent.getBroadcast(context, REQUEST_ANOTHER, another, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        manager.updateAppWidget(ids, views)
    }

    private fun open(context: Context, action: String, id: String?, request: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply { id?.let { putExtra(EXTRA_ID, it) } }
        return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val ACTION_TONIGHT = "app.ajimi.action.TONIGHT"
        const val ACTION_RESTAURANT = "app.ajimi.action.RESTAURANT"
        const val EXTRA_ID = "id"
        private const val ACTION_ANOTHER = "app.ajimi.action.WIDGET_ANOTHER"
        private const val PREFS = "widget"
        private const val KEY_LAST = "last"
        private const val REQUEST_TONIGHT = 1
        private const val REQUEST_RESTAURANT = 2
        private const val REQUEST_ANOTHER = 3
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
