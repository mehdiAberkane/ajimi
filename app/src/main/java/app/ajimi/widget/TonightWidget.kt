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
import app.ajimi.OpenLink
import app.ajimi.R
import app.ajimi.data.OpenTarget
import app.ajimi.data.TonightRadiusStore
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.toCandidate
import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.Tonight
import app.ajimi.domain.tonight.TonightFilter
import app.ajimi.ui.components.Shown
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * Widget « Ce soir ? » : propose un resto du carnet au hasard, parmi ceux qui ne sont pas fermés à cette
 * heure, et assez proches de la dernière position lue par l'app (AJI-172). « Un autre » tire à nouveau ; toucher le resto ouvre sa fiche, toucher le titre ouvre « Ce soir ? ».
 * Tout est lu sur le téléphone ; le widget n'affiche que le nom, la cuisine, le quartier et la note.
 */
class TonightWidget : AppWidgetProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun database(): AjimiDatabase
        fun location(): CurrentLocation
        fun radius(): TonightRadiusStore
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
        val deps = EntryPointAccessors.fromApplication(context, Deps::class.java)
        val candidates = runCatching { deps.database().restaurantDao().observeSummaries().first() }.getOrDefault(emptyList())
            .map { it.toCandidate() }.filter { it.name.isNotBlank() }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val open = suggestions(candidates, deps.location().last(), deps.radius().radiusKm.value)
        val pick = Tonight.pick(open, prefs.getString(KEY_LAST, null))
        prefs.edit { putString(KEY_LAST, pick?.id) }

        val views = RemoteViews(context.packageName, R.layout.widget_tonight)
        if (pick == null) {
            views.setTextViewText(R.id.widget_name, context.getString(R.string.widget_empty))
            views.setTextViewText(
                R.id.widget_details,
                context.getString(if (candidates.isEmpty()) R.string.widget_empty_details else R.string.widget_none_near),
            )
            views.setViewVisibility(R.id.widget_details, View.VISIBLE)
        } else {
            views.setTextViewText(R.id.widget_name, pick.name)
            val score = pick.average?.let { context.getString(R.string.average_out_of_ten, Shown.score(it)) }
            val toTry = context.getString(R.string.widget_to_try).takeIf { pick.visitCount == 0 }
            val details = listOfNotNull(pick.cuisine, pick.district, score ?: toTry).filter(String::isNotBlank).joinToString(" · ")
            views.setTextViewText(R.id.widget_details, details)
            views.setViewVisibility(R.id.widget_details, if (details.isEmpty()) View.GONE else View.VISIBLE)
        }
        val tonight = OpenLink.pending(context, OpenTarget.Tonight)
        views.setOnClickPendingIntent(R.id.widget_title, tonight)
        views.setOnClickPendingIntent(R.id.widget_pick, pick?.let { OpenLink.pending(context, OpenTarget.Restaurant(it.id)) } ?: tonight)
        val another = Intent(context, TonightWidget::class.java).setAction(ACTION_ANOTHER)
        views.setOnClickPendingIntent(
            R.id.widget_another,
            PendingIntent.getBroadcast(
                context,
                REQUEST_ANOTHER,
                another,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        manager.updateAppWidget(ids, views)
    }

    companion object {
        /** Les restos à tirer au sort : à [radiusKm] au plus de [here], et pas fermés à cette heure. */
        internal fun suggestions(
            candidates: List<Candidate>,
            here: LatLng?,
            radiusKm: Int?,
            now: LocalDateTime = LocalDateTime.now(),
        ): List<Candidate> = Tonight.filter(Tonight.reach(candidates, here, radiusKm).near, TonightFilter(openNow = true), now)

        private const val ACTION_ANOTHER = "app.ajimi.action.WIDGET_ANOTHER"
        private const val PREFS = "widget"
        private const val KEY_LAST = "last"
        private const val REQUEST_ANOTHER = 3
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
