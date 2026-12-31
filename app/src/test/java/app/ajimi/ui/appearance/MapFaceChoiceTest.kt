package app.ajimi.ui.appearance

import android.content.Context
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.ajimi.data.appearance.AppearanceStore
import app.ajimi.ui.map.MapFace
import app.ajimi.ui.theme.Palette
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

/** L'icône de sa position sur la carte (AJI-178). */
@RunWith(RobolectricTestRunner::class)
class MapFaceChoiceTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the chosen icon is remembered on the phone`() {
        val viewModel = AppearanceViewModel(AppearanceStore(context))
        compose.setContent { AppearanceScreen(viewModel) }
        compose.onNodeWithText("Neutre").performScrollTo().assertIsSelected()
        for ((label, face) in listOf("Barbe" to MapFace.BEARD, "Homme" to MapFace.MAN, "Femme" to MapFace.WOMAN, "Point" to MapFace.DOT)) {
            compose.onNodeWithText(label).performScrollTo().performClick().assertIsSelected()
            assertEquals(face, AppearanceStore(context).appearance.value.mapFace)
        }
        compose.onNodeWithText("Neutre").assertIsNotSelected()
    }

    @Test
    fun `an unknown icon becomes the default one, and the palette is kept`() {
        val other = Palette.entries.first { it != Palette.DEFAULT }
        AppearanceStore(context).run { set(appearance.value.copy(palette = other, mapFace = MapFace.WOMAN)) }
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("map_face", "ROBOT").commit()
        assertEquals(other to MapFace.DEFAULT, AppearanceStore(context).appearance.value.let { it.palette to it.mapFace })
    }
}
