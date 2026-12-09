package app.ajimi.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import app.ajimi.R

/** Clair, sombre, ou celui du téléphone. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Les couleurs d'une palette dans un mode : fond, panneaux, cartes, texte, texte discret, bordures, accent. */
data class Tones(
    val bg: Long,
    val panel: Long,
    val card: Long,
    val text: Long,
    val muted: Long,
    val border: Long,
    val accent: Long,
)

/**
 * Les palettes proposées, reprises de celles de Todoom (sauf « Verre », dont l'effet de transparence
 * n'existe pas sur Android). La première, Ajimi, est celle par défaut. Une palette sans [light] ou
 * sans [dark] n'a qu'un mode, et ignore le choix clair / sombre.
 */
enum class Palette(@param:StringRes val label: Int, val dark: Tones?, val light: Tones?, val monospace: Boolean = false) {
    AJIMI(R.string.palette_ajimi, null, null),
    FORET(
        R.string.palette_foret,
        dark = Tones(0xFF0C1812, 0xFF13251C, 0xFF2B2C21, 0xFFECE8DA, 0xFFA3AE99, 0xFF5A8A68, 0xFFE0A43A),
        light = Tones(0xFFEEF3E6, 0xFFFBFAF3, 0xFFFFFDF6, 0xFF1F2A1C, 0xFF56664D, 0xFF5F7D4C, 0xFF276B33),
    ),
    OCEAN(
        R.string.palette_ocean,
        dark = Tones(0xFF04121F, 0xFF082237, 0xFF123A56, 0xFFE6F6FF, 0xFF9FC4D9, 0xFF3A86AD, 0xFF2DE2E6),
        light = Tones(0xFFEAF8F6, 0xFFF6FCFB, 0xFFFFFFFF, 0xFF0D2F3A, 0xFF3F6370, 0xFF3F8F8C, 0xFF006670),
    ),
    SAKURA(
        R.string.palette_sakura,
        dark = Tones(0xFF1C0F1F, 0xFF291630, 0xFF3A2244, 0xFFFBEAF1, 0xFFCFB0C0, 0xFF8A5A98, 0xFFFF8FB8),
        light = Tones(0xFFFFF5F7, 0xFFFFFAFB, 0xFFFFFFFF, 0xFF3A1F2B, 0xFF75485A, 0xFFB8607A, 0xFFB0125A),
    ),
    MANGA(
        R.string.palette_manga,
        dark = Tones(0xFF0B0B0B, 0xFF171717, 0xFF242424, 0xFFF6F2E8, 0xFFBDB8AB, 0xFFF1EDE2, 0xFFFF6379),
        light = Tones(0xFFF1EDE2, 0xFFFBF8EF, 0xFFFFFFFF, 0xFF111111, 0xFF55514A, 0xFF111111, 0xFFC8001C),
    ),
    CONTRASTE(
        R.string.palette_contraste,
        dark = Tones(0xFF000000, 0xFF000000, 0xFF1A1A1A, 0xFFFFFFFF, 0xFFD6D6D6, 0xFFFFFFFF, 0xFFFFD500),
        light = Tones(0xFFFFFFFF, 0xFFFFFFFF, 0xFFF0F0F0, 0xFF000000, 0xFF2B2B2B, 0xFF000000, 0xFF5E4A00),
    ),
    PAPIER(
        R.string.palette_papier,
        dark = null,
        light = Tones(0xFFF3EAD3, 0xFFFAF3E0, 0xFFFFFDF4, 0xFF1B2A4A, 0xFF4F5A73, 0xFF8A7C55, 0xFF1F4FA8),
    ),
    NEON(
        R.string.palette_neon,
        dark = Tones(0xFF0D0221, 0xFF1B0745, 0xFF240B58, 0xFFFBF6FF, 0xFFBBA9E8, 0xFF7A4BD1, 0xFFFF4AA8),
        light = null,
    ),
    TERMINAL(
        R.string.palette_terminal,
        dark = Tones(0xFF050A05, 0xFF0A140A, 0xFF0F200F, 0xFF5DFF7A, 0xFF4FCF6A, 0xFF2F8F2F, 0xFF5DFF7A),
        light = null,
        monospace = true,
    ),
    ;

    val hasOneMode: Boolean get() = this != AJIMI && (dark == null || light == null)

    /** Le mode affiché : celui choisi, sauf si la palette n'en a qu'un. */
    fun isDark(mode: ThemeMode, systemDark: Boolean): Boolean = when {
        this != AJIMI && light == null -> true
        this != AJIMI && dark == null -> false
        else -> when (mode) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    }

    fun scheme(dark: Boolean): ColorScheme {
        val tones = (if (dark) this.dark else light) ?: return if (dark) AjimiDarkColors else AjimiLightColors
        return tones.toScheme(dark)
    }

    companion object {
        val DEFAULT = AJIMI

        /** Une palette enregistrée par une autre version, inconnue de celle-ci : la palette par défaut. */
        fun of(name: String?): Palette = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** Le texte lisible sur [background] : noir ou blanc. */
internal fun contentOn(background: Color): Color = if (background.luminance() > 0.4f) Color.Black else Color.White

internal fun Tones.toScheme(dark: Boolean): ColorScheme {
    val bg = Color(bg)
    val panel = Color(panel)
    val card = Color(card)
    val text = Color(text)
    val muted = Color(muted)
    val border = Color(border)
    val accent = Color(accent)
    val accentContainer = lerp(bg, accent, 0.28f)
    val borderContainer = lerp(bg, border, 0.28f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = contentOn(accent),
        primaryContainer = accentContainer,
        onPrimaryContainer = text,
        inversePrimary = accent,
        secondary = border,
        onSecondary = contentOn(border),
        secondaryContainer = borderContainer,
        onSecondaryContainer = text,
        tertiary = accent,
        onTertiary = contentOn(accent),
        tertiaryContainer = accentContainer,
        onTertiaryContainer = text,
        background = bg,
        onBackground = text,
        surface = bg,
        onSurface = text,
        surfaceVariant = card,
        onSurfaceVariant = muted,
        surfaceTint = accent,
        inverseSurface = text,
        inverseOnSurface = bg,
        outline = border,
        outlineVariant = lerp(bg, border, 0.45f),
        surfaceBright = panel,
        surfaceDim = bg,
        surfaceContainerLowest = bg,
        surfaceContainerLow = lerp(bg, panel, 0.5f),
        surfaceContainer = panel,
        surfaceContainerHigh = lerp(panel, card, 0.5f),
        surfaceContainerHighest = card,
    )
}
