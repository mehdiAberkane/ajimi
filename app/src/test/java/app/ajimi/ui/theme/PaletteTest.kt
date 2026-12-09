package app.ajimi.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaletteTest {
    @Test
    fun `the mode follows the choice, or the phone`() {
        assertTrue(Palette.FORET.isDark(ThemeMode.DARK, systemDark = false))
        assertFalse(Palette.FORET.isDark(ThemeMode.LIGHT, systemDark = true))
        assertTrue(Palette.AJIMI.isDark(ThemeMode.SYSTEM, systemDark = true))
    }

    @Test
    fun `a palette with one mode ignores the choice`() {
        assertTrue(Palette.NEON.isDark(ThemeMode.LIGHT, systemDark = false))
        assertFalse(Palette.PAPIER.isDark(ThemeMode.DARK, systemDark = true))
        assertTrue(Palette.TERMINAL.hasOneMode)
        assertFalse(Palette.AJIMI.hasOneMode)
    }

    @Test
    fun `an unknown palette falls back to the default`() {
        assertEquals(Palette.AJIMI, Palette.of("VERRE"))
        assertEquals(Palette.AJIMI, Palette.of(null))
        assertEquals(Palette.SAKURA, Palette.of("SAKURA"))
    }

    @Test
    fun `text on the accent stays readable`() {
        assertEquals(Color.Black, contentOn(Color(0xFFFFD500)))
        assertEquals(Color.White, contentOn(Color(0xFF276B33)))
        Palette.entries.filter { it != Palette.AJIMI }.forEach { palette ->
            listOf(true, false).forEach { dark -> palette.scheme(dark) }
        }
    }
}
