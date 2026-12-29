package app.ajimi.ui.tonight

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import app.ajimi.data.TonightRadiusStore
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.geo.PlacePosition
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.Tonight
import app.ajimi.domain.tonight.TonightFilter
import app.ajimi.ui.nearby.Locating
import app.ajimi.widget.TonightWidget
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** « Ce soir ? » autour du téléphone (AJI-172). Restos inventés. */
@RunWith(RobolectricTestRunner::class)
class TonightRadiusTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val lyon = LatLng(45.76, 4.84)
    private val near = candidate("Chez Lu", "Croix-Rousse", LatLng(45.774, 4.83))
    private val far = candidate("Big Zoe", "Brooklyn", LatLng(40.71, -74.0))
    private val lost = candidate("Nulle Part", "Ailleurs", null)
    private val all = listOf(near, far, lost)

    private fun candidate(name: String, district: String, at: LatLng?) =
        Candidate(name, name, district, "", null, visitCount = 0, average = null, position = at?.let { PlacePosition(it, false) })

    private fun names(state: TonightState) = state.results.map { it.name }

    @Test
    fun `new york is not suggested from lyon`() {
        val state = tonightState(all, Around(here = lyon, locating = Locating.FOUND), TonightFilter(districts = setOf("Brooklyn")))
        assertEquals(emptyList(), names(state))
        val open = tonightState(all, Around(here = lyon, locating = Locating.FOUND), TonightFilter(), picked = far.id)
        assertEquals(listOf("Chez Lu"), names(open))
        assertNull(open.picked)
        assertEquals(1 to 1, open.reach.farther to open.reach.withoutPosition)
        assertEquals(listOf("Croix-Rousse"), open.districts, "pas de quartier où rien n'est proposé")
        assertEquals(listOf("Brooklyn", "Croix-Rousse"), state.districts, "un quartier choisi reste là, pour l'enlever")
        assertEquals(3, open.total)
    }

    @Test
    fun `nothing is drawn while the position is sought, everything if it can't be found`() {
        for (step in listOf(Locating.WAITING, Locating.IN_PROGRESS)) {
            assertEquals(emptyList(), names(tonightState(all, Around(locating = step), TonightFilter())))
            assertEquals(1, names(tonightState(all, Around(here = lyon, locating = step), TonightFilter())).size, "la dernière connue sert")
        }
        for (step in listOf(Locating.DENIED, Locating.UNAVAILABLE)) {
            assertEquals(3, names(tonightState(all, Around(locating = step), TonightFilter())).size)
        }
        assertEquals(3, names(tonightState(all, Around(radiusKm = null), TonightFilter())).size)
    }

    @Test
    fun `the widget draws among the close ones that are not closed`() {
        val monday = LocalDateTime.of(2026, 12, 28, 20, 0)
        val closed = near.copy(id = "fermé", hours = OpeningHours.parse("Tu-Su 19:00-23:00"))
        fun ids(here: LatLng?, km: Int?) = TonightWidget.suggestions(all + closed, here, km, monday).map { it.id }
        assertEquals(listOf(near.id), ids(lyon, 40))
        assertEquals(listOf(near.id, far.id, lost.id), ids(lyon, null))
        assertEquals(listOf(near.id, far.id, lost.id), ids(null, 40), "sans position connue, comme avant")
    }

    @Test
    fun `the radius is remembered on the phone`() {
        assertEquals(40, TonightRadiusStore(context).radiusKm.value)
        TonightRadiusStore(context).set(10)
        assertEquals(10, TonightRadiusStore(context).radiusKm.value)
        TonightRadiusStore(context).set(7)
        assertEquals(10, TonightRadiusStore(context).radiusKm.value, "pas un rayon proposé")
        TonightRadiusStore(context).set(null)
        assertNull(TonightRadiusStore(context).radiusKm.value)
        context.getSharedPreferences("tonight", Context.MODE_PRIVATE).edit().putInt("radius_km", -3).commit()
        assertEquals(Tonight.DEFAULT_RADIUS_KM, TonightRadiusStore(context).radiusKm.value)
    }

    @Test
    fun `the last position is kept rounded, and forgotten without the permission`() = runTest {
        val location = CurrentLocation(context)
        assertNull(location.last())
        assertTrue(location.shouldAskTonight())
        assertFalse(location.shouldAskTonight())
        assertTrue(location.shouldAskOnMap(), "la carte pose sa propre question")

        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = shadowOf(context.getSystemService(LocationManager::class.java))
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        val answer = async { location.get() }
        yield()
        manager.simulateLocation(
            Location(LocationManager.NETWORK_PROVIDER).apply {
                latitude = 45.76432
                longitude = 4.83571
            },
        )
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(45.76432 to 4.83571, answer.await())
        assertEquals(LatLng(45.76, 4.84), CurrentLocation(context).last())

        shadowOf(context).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertNull(location.last())
    }
}
