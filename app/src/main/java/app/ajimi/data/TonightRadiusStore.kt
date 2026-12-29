package app.ajimi.data

import android.content.Context
import androidx.core.content.edit
import app.ajimi.domain.tonight.Tonight
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Jusqu'où « Ce soir ? » et son widget cherchent (AJI-172), retenu sur ce téléphone seulement. */
@Singleton
class TonightRadiusStore @Inject constructor(@param:ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("tonight", Context.MODE_PRIVATE)
    private val mutableRadius = MutableStateFlow(read())

    /** En kilomètres ; `null` pour « Partout ». */
    val radiusKm: StateFlow<Int?> = mutableRadius.asStateFlow()

    fun set(km: Int?) {
        if (km != null && km !in Tonight.RADII_KM) return
        prefs.edit { putInt(RADIUS, km ?: EVERYWHERE) }
        mutableRadius.value = km
    }

    private fun read(): Int? = when (val km = prefs.getInt(RADIUS, Tonight.DEFAULT_RADIUS_KM)) {
        EVERYWHERE -> null
        in Tonight.RADII_KM -> km
        else -> Tonight.DEFAULT_RADIUS_KM
    }

    private companion object {
        const val RADIUS = "radius_km"
        const val EVERYWHERE = 0
    }
}
