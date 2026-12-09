package app.ajimi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

// Une palette chaude, « terre cuite et bouillon », la même sur tous les téléphones :
// pas de couleurs dynamiques, pour que tous les membres voient le même carnet.
private val Terracotta = Color(0xFFB5482A)
private val TerracottaLight = Color(0xFFFFB59E)
private val Broth = Color(0xFF7A5C2E)
private val BrothLight = Color(0xFFE9C38A)
private val Herb = Color(0xFF4F6B3A)
private val HerbLight = Color(0xFFB4D29A)

internal val AjimiLightColors = lightColorScheme(
    primary = Terracotta,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBD0),
    onPrimaryContainer = Color(0xFF3B0A00),
    secondary = Broth,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDEA8),
    onSecondaryContainer = Color(0xFF281800),
    tertiary = Herb,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD0EFB4),
    onTertiaryContainer = Color(0xFF0D2000),
    background = Color(0xFFFBF8F3),
    onBackground = Color(0xFF221A16),
    surface = Color(0xFFFBF8F3),
    onSurface = Color(0xFF221A16),
    surfaceVariant = Color(0xFFF3E4DC),
    onSurfaceVariant = Color(0xFF53433E),
    outline = Color(0xFF85736D),
)

internal val AjimiDarkColors = darkColorScheme(
    primary = TerracottaLight,
    onPrimary = Color(0xFF5F1600),
    primaryContainer = Color(0xFF8A3016),
    onPrimaryContainer = Color(0xFFFFDBD0),
    secondary = BrothLight,
    onSecondary = Color(0xFF422C00),
    secondaryContainer = Color(0xFF5E4417),
    onSecondaryContainer = Color(0xFFFFDEA8),
    tertiary = HerbLight,
    onTertiary = Color(0xFF213600),
    tertiaryContainer = Color(0xFF384F25),
    onTertiaryContainer = Color(0xFFD0EFB4),
    background = Color(0xFF1A1411),
    onBackground = Color(0xFFF0DFD9),
    surface = Color(0xFF1A1411),
    onSurface = Color(0xFFF0DFD9),
    surfaceVariant = Color(0xFF53433E),
    onSurfaceVariant = Color(0xFFD8C2BA),
    outline = Color(0xFFA08C86),
)

/** Le thème choisi dans « Apparence » ; par défaut, la palette Ajimi qui suit le mode du téléphone. */
@Composable
fun AjimiTheme(
    palette: Palette = Palette.DEFAULT,
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = palette.isDark(mode, isSystemInDarkTheme())
    MaterialTheme(
        colorScheme = palette.scheme(dark),
        typography = if (palette.monospace) MonospaceTypography else MaterialTheme.typography,
        content = content,
    )
}

private val MonospaceTypography: Typography by lazy {
    val base = Typography()
    fun TextStyle.mono() = copy(fontFamily = FontFamily.Monospace)
    base.copy(
        displayLarge = base.displayLarge.mono(), displayMedium = base.displayMedium.mono(), displaySmall = base.displaySmall.mono(),
        headlineLarge = base.headlineLarge.mono(), headlineMedium = base.headlineMedium.mono(), headlineSmall = base.headlineSmall.mono(),
        titleLarge = base.titleLarge.mono(), titleMedium = base.titleMedium.mono(), titleSmall = base.titleSmall.mono(),
        bodyLarge = base.bodyLarge.mono(), bodyMedium = base.bodyMedium.mono(), bodySmall = base.bodySmall.mono(),
        labelLarge = base.labelLarge.mono(), labelMedium = base.labelMedium.mono(), labelSmall = base.labelSmall.mono(),
    )
}
