package app.ajimi.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.ajimi.domain.map.PinKind
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Les épingles de la carte (AJI-134, AJI-177), dessinées pour de vrai. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xxhdpi")
class PinShapesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    @Test
    fun `each kind is recognised by its shape alone`() {
        val shapes = PinKind.entries.map { kind -> pinBitmap(context, kind, false).pixels().map { Color.alpha(it) > 128 } }
        for (a in shapes.indices) {
            for (b in 0 until a) {
                val different = shapes[a].indices.count { shapes[a][it] != shapes[b][it] }
                assertTrue(
                    different > shapes[a].size / 20,
                    "${PinKind.entries[a]} et ${PinKind.entries[b]} se ressemblent : $different pixels",
                )
            }
        }
    }

    @Test
    fun `a pin is filled with its colour, an approximate one is hollow, and none is cut`() {
        for (kind in PinKind.entries) {
            for (approximate in listOf(false, true)) {
                val pin = pinBitmap(context, kind, approximate)
                assertEquals(if (approximate) Color.WHITE else kind.color.toArgb(), pin.getPixel(pin.width / 2, pin.height / 2))
                assertTrue(pin.pixels().any { it == kind.color.toArgb() })
                val last = pin.width - 1
                for (i in 0..last) {
                    for (edge in listOf(pin.getPixel(i, 0), pin.getPixel(i, last), pin.getPixel(0, i), pin.getPixel(last, i))) {
                        assertEquals(0, Color.alpha(edge), "$kind dépasse de son image")
                    }
                }
            }
        }
    }

    @Test
    fun `a place to try is green`() {
        val color = PinKind.TO_TRY.color
        assertTrue(color.green > color.red && color.green > color.blue)
    }
}
