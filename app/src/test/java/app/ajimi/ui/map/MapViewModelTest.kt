package app.ajimi.ui.map

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.appearance.AppearanceStore
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.map.TrackFile
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.map.Pin
import app.ajimi.domain.map.PinKind
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Données inventées. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MapViewModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    init {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    private val appearance = AppearanceStore(context)
    private val map = MapViewModel(
        restaurants,
        ThemeListRepository(phone.db.themeListDao(), phone.session),
        TrackFile(context),
        CurrentLocation(context),
        appearance,
    )

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    private suspend fun resto(name: String, cuisine: String, latitude: Double?) = restaurants.save(
        null,
        RestaurantFields(name, "", "", cuisine, null, emptyList(), "", "", latitude = latitude, longitude = latitude?.let { 4.8 }),
    )

    private suspend fun shows(vararg names: String) = map.view.filterNotNull().first { of ->
        of.pins.pins.map { it.name }.toSet() ==
            names.toSet()
    }

    @Test
    fun `filters and search choose the pins, and clearing brings them all back`() = runTest {
        phone.start()
        val lu = resto("Lu", "Chinois", 45.75)
        resto("Ko", "Japonais", 45.76)
        resto("Sans adresse", "Japonais", null)
        VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
            .save(null, lu, VisitFields(20_000, null, ""))
        assertEquals(3, shows("Lu", "Ko").total)

        map.showTried(true)
        shows("Lu")
        map.showTried(false)
        shows("Ko")
        map.showTried(null)
        shows("Lu", "Ko")

        map.search("sans adresse")
        val hit = map.hits.filterNotNull().first { it.isNotEmpty() }.single()
        assertFalse(hit.onMap)
        map.focus(hit)
        assertNull(map.focus.value, "rien à montrer sur la carte")
        shows()
        map.clearAll()
        shows("Lu", "Ko")
        assertNull(map.hits.first { it == null })
    }

    @Test
    fun `the position is read at the first opening only`() {
        assertTrue(map.firstOpening())
        assertFalse(map.firstOpening())
    }

    @Test
    fun `a touched pin is chosen without moving the map`() {
        val pin = Pin("a", "Chez Lu", 48.85, 2.35, PinKind.TRIED)
        map.select(pin)
        map.select(pin)
        val hit = map.focus.value
        assertEquals("a" to true, hit?.let { it.id to it.tried })
        assertEquals(hit, map.memory.focused, "déjà sous les yeux : pas de recentrage, même touchée deux fois")

        // Choisi ensuite dans la recherche, le même resto recentre la carte.
        map.focus(null)
        map.focus(hit)
        assertNull(map.memory.focused)
    }

    @Test
    fun `the icon of my position follows the setting`() = runTest {
        assertEquals(MapFace.NEUTRAL, map.face.first())
        appearance.set(appearance.appearance.value.copy(mapFace = MapFace.BEARD))
        assertEquals(MapFace.BEARD, map.face.first { it != MapFace.NEUTRAL })
    }
}
