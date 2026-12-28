package app.ajimi.widget

import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import app.ajimi.R
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowPackageManager
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le widget « Prochaine sortie » (AJI-158), avec une vraie base. */
@RunWith(RobolectricTestRunner::class)
class OutingWidgetTest {
    private val context = RuntimeEnvironment.getApplication()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val day = LocalDate.of(2026, 12, 26)

    @AfterTest
    fun close() = phone.close()

    private suspend fun outing(id: String, date: LocalDate, hour: Int, vararg fields: Pair<String, JsonElement>) = phone.session.patch(
        EntityType.OUTING,
        id,
        mapOf("dateEpochDay" to JsonPrimitive(date.toEpochDay()), "minuteOfDay" to JsonPrimitive(hour * 60)) + fields,
    )

    private suspend fun shown(now: LocalDateTime) = nextOuting(phone.db, now)?.row?.outing?.id

    private suspend fun drawn(now: LocalDateTime): View =
        OutingWidget.views(context, nextOuting(phone.db, now), now.toLocalDate()).apply(context, FrameLayout(context))

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun View.visible(id: Int) = findViewById<View>(id).visibility == View.VISIBLE

    @Test
    fun `it moves on to the next outing, after the meal and after midnight`() = runTest {
        phone.start()
        outing("noon", day, 12)
        outing("night", day, 22)
        outing("later", day.plusDays(1), 20)
        assertEquals("noon", shown(day.atTime(9, 0)))
        assertEquals("night", shown(day.atTime(15, 0)))
        assertEquals("night", shown(day.atTime(23, 59)))
        assertEquals("later", shown(day.plusDays(1).atStartOfDay()))
        assertNull(shown(day.plusDays(2).atStartOfDay()))
        phone.session.patch(EntityType.OUTING, "noon", mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(1L)))
        assertEquals("night", shown(day.atTime(9, 0)))
    }

    @Test
    fun `tomorrow becomes today at midnight`() = runTest {
        phone.start()
        outing("o", day, 20, "title" to JsonPrimitive("Anniversaire"))
        assertTrue("Demain" in drawn(day.minusDays(1).atTime(23, 59)).text(R.id.outing_when))
        val today = drawn(day.atStartOfDay())
        assertTrue("Aujourd'hui" in today.text(R.id.outing_when))
        assertEquals("Anniversaire", today.text(R.id.outing_name))
        assertTrue(!today.visible(R.id.outing_actions), "sans resto, ni itinéraire ni appel")
    }

    @Test
    fun `the buttons are there when the phone can open them and the place has what they need`() = runTest {
        phone.start()
        phone.session.patch(
            EntityType.RESTAURANT,
            "r",
            mapOf(
                "name" to JsonPrimitive("Chez Lu"),
                "phone" to JsonPrimitive("04 00 00 00 00"),
                "address" to JsonPrimitive("1 rue Inventée"),
            ),
        )
        outing("o", day, 20, "restaurantId" to JsonPrimitive("r"))
        assertTrue(!drawn(day.atTime(9, 0)).visible(R.id.outing_actions), "aucune appli de cartes ni d'appel")

        canOpen(Intent.ACTION_DIAL, "tel")
        val call = drawn(day.atTime(9, 0))
        assertEquals("Chez Lu", call.text(R.id.outing_name))
        assertTrue(call.visible(R.id.outing_call) && !call.visible(R.id.outing_directions))

        canOpen(Intent.ACTION_VIEW, "geo")
        assertTrue(drawn(day.atTime(9, 0)).visible(R.id.outing_directions))
    }

    private fun canOpen(action: String, scheme: String) {
        val packages: ShadowPackageManager = shadowOf(context.packageManager)
        val component = android.content.ComponentName("essai", "essai.$scheme")
        packages.addActivityIfNotPresent(component)
        packages.addIntentFilterForActivity(
            component,
            android.content.IntentFilter(action).apply {
                addDataScheme(scheme)
                addCategory(Intent.CATEGORY_DEFAULT)
            },
        )
    }

    @Test
    fun `nothing planned says so`() = runTest {
        phone.start()
        assertEquals("Rien de prévu", drawn(day.atTime(9, 0)).text(R.id.outing_name))
    }
}
