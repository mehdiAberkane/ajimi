package app.ajimi.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import androidx.core.net.toUri
import app.ajimi.OpenLink
import app.ajimi.R
import app.ajimi.data.OpenTarget
import app.ajimi.data.OutingRepository
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.OutingRow
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.outing.NextOuting
import app.ajimi.domain.outing.OutingTime
import app.ajimi.domain.restaurant.Directions
import app.ajimi.domain.restaurant.PhoneNumber
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Ce que montre le widget : la sortie, et son resto s'il est encore dans le carnet. */
internal data class NextOutingView(val row: OutingRow, val place: RestaurantEntity?)

internal suspend fun nextOuting(db: AjimiDatabase, now: LocalDateTime): NextOutingView? {
    val row = db.outingDao().observeFrom(now.toLocalDate().toEpochDay()).first()
        .firstOrNull { !NextOuting.isOver(it.outing.dateEpochDay, it.outing.minuteOfDay, now) } ?: return null
    return NextOutingView(row, db.restaurantDao().get(row.outing.restaurantId))
}

/**
 * Widget « Prochaine sortie » (AJI-158) : quand et où, avec l'itinéraire et l'appel. Toucher la sortie ouvre la fiche du
 * resto. Tout est lu sur le téléphone ; il se met à jour quand le carnet change, à la fin de la sortie et à minuit.
 */
class OutingWidget : AppWidgetProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun database(): AjimiDatabase
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) refresh(context)
    }

    override fun onDisabled(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(refreshIntent(context))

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

    companion object {
        private const val ACTION_REFRESH = "app.ajimi.action.OUTING_WIDGET_REFRESH"
        private const val REQUEST_REFRESH = 4
        private const val REQUEST_DIRECTIONS = 5
        private const val REQUEST_CALL = 6

        /** Assez pour qu'Android regroupe les réveils, pas assez pour se voir. */
        private const val WINDOW_MILLIS = 10 * 60 * 1000L
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })

        /** Redessine le widget, s'il est posé, et prévoit le prochain changement. */
        suspend fun update(context: Context, now: LocalDateTime = LocalDateTime.now()) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, OutingWidget::class.java))
            if (ids.isEmpty()) return
            val next = nextOuting(EntryPointAccessors.fromApplication(context, Deps::class.java).database(), now)
            manager.updateAppWidget(ids, views(context, next, now.toLocalDate()))
            val change = NextOuting.nextChange(next?.row?.outing?.dateEpochDay, next?.row?.outing?.minuteOfDay ?: 0, now)
            // Sans réveiller le téléphone : l'alarme sonne au plus tard quand on le rallume. Ni exacte, ni permission.
            context.getSystemService(AlarmManager::class.java).setWindow(
                AlarmManager.RTC,
                change.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                WINDOW_MILLIS,
                refreshIntent(context),
            )
        }

        internal fun views(context: Context, next: NextOutingView?, today: LocalDate): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_outing)
            if (next == null) {
                views.setTextViewText(R.id.outing_when, context.getString(R.string.outing_widget_title))
                views.setTextViewText(R.id.outing_name, context.getString(R.string.outing_widget_empty))
                views.setOnClickPendingIntent(R.id.outing_root, OpenLink.pending(context, OpenTarget.Calendar))
                views.setViewVisibility(R.id.outing_actions, View.GONE)
                return views
            }
            val outing = next.row.outing
            val place = next.place
            views.setTextViewText(R.id.outing_when, moment(context, outing.dateEpochDay, outing.minuteOfDay, today))
            val name = place?.name?.ifBlank { null } ?: outing.title.ifBlank { context.getString(R.string.outing_untitled) }
            views.setTextViewText(R.id.outing_name, name)
            views.setOnClickPendingIntent(R.id.outing_root, OpenLink.pending(context, OpenTarget.OutingPlace(outing.id)))
            val directions = place?.let { Directions.uri(it.name, it.address, it.latitude, it.longitude, it.sourceUrl) }
                ?.let { external(context, REQUEST_DIRECTIONS, Intent(Intent.ACTION_VIEW, it.toUri())) }
            // ACTION_DIAL ouvre le clavier avec le numéro : c'est l'utilisateur qui lance l'appel.
            val call = place?.let { PhoneNumber.dial(it.phone) }
                ?.let { external(context, REQUEST_CALL, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", it, null))) }
            action(views, R.id.outing_directions, directions)
            action(views, R.id.outing_call, call)
            views.setViewVisibility(R.id.outing_actions, if (directions == null && call == null) View.GONE else View.VISIBLE)
            return views
        }

        private fun action(views: RemoteViews, id: Int, intent: PendingIntent?) {
            views.setViewVisibility(id, if (intent == null) View.GONE else View.VISIBLE)
            intent?.let { views.setOnClickPendingIntent(id, it) }
        }

        /** Une autre appli, ou `null` si aucune ne sait ouvrir : le bouton ne ferait rien. */
        private fun external(context: Context, request: Int, intent: Intent): PendingIntent? {
            if (intent.resolveActivity(context.packageManager) == null) return null
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun moment(context: Context, epochDay: Long, minuteOfDay: Int, today: LocalDate): String {
            val time = OutingTime.time(minuteOfDay).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
            val day = FieldBounds.day(epochDay)
            return when (day) {
                today -> context.getString(R.string.outing_reminder_today, time)
                today.plusDays(1) -> context.getString(R.string.outing_reminder_tomorrow, time)
                else -> {
                    val locale = Locale.getDefault()
                    val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
                    val text = day.format(DateTimeFormatter.ofPattern(pattern, locale)).replaceFirstChar { it.titlecase(locale) }
                    context.getString(R.string.outing_widget_on, text, time)
                }
            }
        }

        private fun refreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_REFRESH,
            Intent(context, OutingWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Redessine le widget à chaque écriture d'une sortie ou d'un resto, qu'elle vienne d'ici ou de la synchro. */
@Singleton
class OutingWidgetRefresher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val outings: OutingRepository,
) {
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        // Pas de distinctUntilChanged : l'adresse ou le téléphone du resto, absents de ces lignes, comptent aussi.
        scope.launch {
            outings.observeFrom(LocalDate.now().minusDays(1)).debounce(SETTLE_MILLIS).collect {
                runCatching { OutingWidget.update(context) }
            }
        }
    }

    private companion object {
        const val SETTLE_MILLIS = 500L
    }
}
