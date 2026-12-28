package app.ajimi

import android.content.Context
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.ajimi.data.OpenTarget
import app.ajimi.data.RestaurantRepository
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Les raccourcis de l'icône (AJI-158), et le dernier resto ouvert sur ce téléphone.
 *
 * Publiés par l'app, pas déclarés dans un `shortcuts.xml` : Android ferme tous les écrans ouverts avant de lancer un
 * raccourci déclaré, et une saisie en cours serait perdue.
 */
@Singleton
class AppShortcuts @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val restaurants: RestaurantRepository,
    private val status: ObserveNotebookStatus,
) {
    private val prefs = context.getSharedPreferences("shortcuts", Context.MODE_PRIVATE)
    private val mutableLast = MutableStateFlow(prefs.getString(KEY_LAST, null))

    /** Le dernier resto ouvert ; il a pu être supprimé depuis. */
    val last: StateFlow<String?> = mutableLast.asStateFlow()

    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    fun opened(restaurantId: String) {
        prefs.edit { putString(KEY_LAST, restaurantId) }
        mutableLast.value = restaurantId
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        val place = last.flatMapLatest { id -> if (id == null) flowOf(null) else restaurants.observe(id) }
            .map { it?.let { r -> r.id to r.name } }
        scope.launch {
            // Sans carnet, ces écrans n'existent pas encore.
            combine(status().map { it is NotebookStatus.Configured }, place, ::Pair).distinctUntilChanged().collect { (ready, last) ->
                runCatching {
                    if (ready) {
                        ShortcutManagerCompat.setDynamicShortcuts(
                            context,
                            all(last),
                        )
                    } else {
                        ShortcutManagerCompat.removeAllDynamicShortcuts(context)
                    }
                }
            }
        }
    }

    /** @param last id et nom. Il vient en dernier : beaucoup de lanceurs n'en montrent que quatre. */
    internal fun all(last: Pair<String, String>?): List<ShortcutInfoCompat> = listOfNotNull(
        shortcut("new-visit", R.string.shortcut_new_visit, R.drawable.ic_shortcut_visit, OpenTarget.NewVisit),
        shortcut("tonight", R.string.tab_tonight, R.drawable.ic_shortcut_tonight, OpenTarget.Tonight),
        shortcut("nearby", R.string.nearby_title, R.drawable.ic_shortcut_nearby, OpenTarget.Nearby),
        shortcut("add", R.string.restaurant_add, R.drawable.ic_shortcut_add, OpenTarget.AddRestaurant),
        last?.takeIf { it.second.isNotBlank() }?.let { (id, name) ->
            // Un id par resto : épinglé sur l'écran d'accueil, le raccourci garde le sien.
            shortcut("restaurant-$id", name.take(NAME_MAX), R.drawable.ic_shortcut_place, OpenTarget.Restaurant(id))
        },
    ).mapIndexed { rank, builder -> builder.setRank(rank).build() }

    private fun shortcut(id: String, label: Int, icon: Int, target: OpenTarget) = shortcut(id, context.getString(label), icon, target)

    private fun shortcut(id: String, label: String, icon: Int, target: OpenTarget) = ShortcutInfoCompat.Builder(context, id)
        .setShortLabel(label)
        .setIcon(IconCompat.createWithResource(context, icon))
        .setIntent(OpenLink.intent(context, target))

    private companion object {
        const val KEY_LAST = "last"
        const val NAME_MAX = 40
    }
}
