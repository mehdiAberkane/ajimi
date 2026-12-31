package app.ajimi.data.appearance

import android.content.Context
import androidx.core.content.edit
import app.ajimi.ui.map.MapFace
import app.ajimi.ui.theme.Palette
import app.ajimi.ui.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class Appearance(
    val palette: Palette = Palette.DEFAULT,
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val mapFace: MapFace = MapFace.DEFAULT,
)

/**
 * L'apparence choisie sur ce téléphone. Elle ne passe pas par le journal : chaque membre garde la sienne.
 */
@Singleton
class AppearanceStore @Inject constructor(@param:ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(read())
    val appearance: StateFlow<Appearance> = mutable.asStateFlow()

    private fun read() = Appearance(
        palette = Palette.of(prefs.getString(KEY_PALETTE, null)),
        mode = ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: ThemeMode.SYSTEM,
        mapFace = MapFace.of(prefs.getString(KEY_MAP_FACE, null)),
    )

    fun set(appearance: Appearance) {
        prefs.edit {
            putString(KEY_PALETTE, appearance.palette.name)
            putString(KEY_MODE, appearance.mode.name)
            putString(KEY_MAP_FACE, appearance.mapFace.name)
        }
        mutable.value = appearance
    }

    private companion object {
        const val KEY_PALETTE = "palette"
        const val KEY_MODE = "mode"
        const val KEY_MAP_FACE = "map_face"
    }
}
