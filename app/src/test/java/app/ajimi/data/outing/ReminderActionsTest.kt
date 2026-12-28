package app.ajimi.data.outing

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.work.Data
import app.ajimi.data.local.RestaurantEntity
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** Les boutons du rappel d'une sortie (AJI-166). */
@RunWith(RobolectricTestRunner::class)
class ReminderActionsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val place = RestaurantEntity("r", name = "Chez Lu", address = "1 rue Inventée")

    private fun buttons(place: RestaurantEntity?, hasPlace: Boolean = true) = OutingReminderWorker.notification(
        context,
        "o",
        Data.Builder().putBoolean(OutingReminderWorker.KEY_HAS_PLACE, hasPlace).build(),
        place,
    ).actions.orEmpty()

    private fun titles(place: RestaurantEntity?, hasPlace: Boolean = true) = buttons(place, hasPlace).map { it.title.toString() }

    @Test
    fun `directions are offered when the phone has a map and the place is known`() {
        assertEquals(listOf("Voir la sortie"), titles(place), "aucune appli de cartes")
        val map = ComponentName("essai", "essai.Cartes")
        val packages = shadowOf(context.packageManager)
        packages.addActivityIfNotPresent(map)
        packages.addIntentFilterForActivity(
            map,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addDataScheme("geo")
                addCategory(Intent.CATEGORY_DEFAULT)
            },
        )

        assertEquals(listOf("Voir la sortie", "Itinéraire"), titles(place))
        val opened = shadowOf(buttons(place).last().actionIntent).savedIntent
        assertEquals("geo:0,0?q=1%20rue%20Invent%C3%A9e", opened.dataString)
        assertEquals(listOf("Voir la sortie"), titles(place.copy(address = "")), "on ne sait pas où c'est")
        assertEquals(listOf("Voir la sortie"), titles(null), "resto supprimé depuis")
        assertEquals(emptyList(), titles(null, hasPlace = false))
    }
}
