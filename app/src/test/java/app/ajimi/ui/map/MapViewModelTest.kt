package app.ajimi.ui.map

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.map.TrackFile
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.map.Pin
import app.ajimi.domain.map.PinKind
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Données inventées. */
@RunWith(RobolectricTestRunner::class)
class MapViewModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val map = MapViewModel(
        RestaurantRepository(phone.db.restaurantDao(), phone.session),
        ThemeListRepository(phone.db.themeListDao(), phone.session),
        TrackFile(context),
        CurrentLocation(context),
    )

    @AfterTest
    fun close() = phone.close()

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
}
