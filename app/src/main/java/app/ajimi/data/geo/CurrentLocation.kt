package app.ajimi.data.geo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * La position approximative du téléphone (réseau, quelques centaines de mètres), lue une fois : au clic sur
 * « Je suis ici » (AJI-11) ou « Me localiser », et à l'ouverture de la carte (AJI-65). Ajimi ne la suit jamais.
 * La carte centrée dessus montre la zone au serveur de tuiles (voir docs/SECURITY.md).
 */
@Singleton
class CurrentLocation @Inject constructor(@param:ApplicationContext private val context: Context) {

    private val prefs = context.getSharedPreferences("location", Context.MODE_PRIVATE)

    /** Vrai une seule fois : la carte ne redemande pas l'accès à chaque ouverture, le bouton est là pour ça. */
    fun shouldAskOnMap(): Boolean {
        if (hasPermission() || prefs.getBoolean(ASKED_ON_MAP, false)) return false
        prefs.edit { putBoolean(ASKED_ON_MAP, true) }
        return true
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** @return (latitude, longitude), ou `null` si la position n'est pas disponible. */
    suspend fun get(): Pair<Double, Double>? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = listOfNotNull(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null,
            LocationManager.NETWORK_PROVIDER,
        ).firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) } ?: return null

        return withTimeoutOrNull(TIMEOUT_MILLIS) {
            suspendCancellableCoroutine { continuation ->
                val cancel = CancellationSignal()
                continuation.invokeOnCancellation { cancel.cancel() }
                try {
                    LocationManagerCompat.getCurrentLocation(
                        manager,
                        provider,
                        cancel,
                        ContextCompat.getMainExecutor(context),
                    ) { location ->
                        continuation.resume(location?.let { it.latitude to it.longitude })
                    }
                } catch (_: SecurityException) {
                    continuation.resume(null)
                }
            }
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 20_000L
        const val ASKED_ON_MAP = "asked_on_map"
    }
}
