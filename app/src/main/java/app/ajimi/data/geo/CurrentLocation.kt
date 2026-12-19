package app.ajimi.data.geo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * La position approximative du téléphone (arrondie par Android, quelques centaines de mètres), lue une fois : au clic sur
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

    /**
     * Une position fraîche, demandée en haute précision ; à défaut, la dernière connue du téléphone si elle a moins de
     * [LAST_KNOWN_MAX_AGE_MILLIS]. La permission reste « approximative » : Android arrondit la position.
     * @return (latitude, longitude), ou `null` si la position n'est pas disponible.
     */
    suspend fun get(): Pair<Double, Double>? {
        if (!hasPermission()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = PROVIDERS.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return null
        // Avec la seule permission approximative, le fournisseur « fused » n'allume pas le GPS : sans position réseau
        // (intérieur, Wi-Fi coupé), rien n'arrivait (AJI-107). On interroge tous les fournisseurs, le premier qui répond gagne.
        val fresh = withTimeoutOrNull(TIMEOUT_MILLIS) { firstAnswer(providers) { current(manager, it) } }
        return (fresh ?: lastKnown(manager, providers))?.let { it.latitude to it.longitude }
    }

    private suspend fun current(manager: LocationManager, provider: String): Location? = suspendCancellableCoroutine { continuation ->
        val cancel = CancellationSignal()
        continuation.invokeOnCancellation { cancel.cancel() }
        val executor = ContextCompat.getMainExecutor(context)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val request = LocationRequest.Builder(0)
                    .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                    .setDurationMillis(TIMEOUT_MILLIS)
                    .build()
                manager.getCurrentLocation(provider, request, cancel, executor) { continuation.resume(it) }
            } else {
                LocationManagerCompat.getCurrentLocation(manager, provider, cancel, executor) { continuation.resume(it) }
            }
        } catch (_: SecurityException) {
            continuation.resume(null)
        } catch (_: IllegalArgumentException) {
            continuation.resume(null)
        }
    }

    private fun lastKnown(manager: LocationManager, providers: List<String>): Location? {
        val oldest = SystemClock.elapsedRealtimeNanos() - LAST_KNOWN_MAX_AGE_MILLIS * 1_000_000
        return providers.mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
            .filter { it.elapsedRealtimeNanos >= oldest }
            .maxByOrNull { it.elapsedRealtimeNanos }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 20_000L
        const val LAST_KNOWN_MAX_AGE_MILLIS = 30 * 60_000L

        /** Avant Android 12, le GPS demande la position précise, qu'Ajimi ne demande pas : il refuse, les autres répondent. */
        val PROVIDERS = listOfNotNull(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        )
        const val ASKED_ON_MAP = "asked_on_map"
    }
}

/** La première réponse non nulle de [ask], posée à tous les [providers] en même temps ; les autres sont annulées. */
internal suspend fun <T : Any> firstAnswer(providers: List<String>, ask: suspend (String) -> T?): T? = coroutineScope {
    val found = CompletableDeferred<T?>()
    val asks = providers.map { provider -> launch { ask(provider)?.let(found::complete) } }
    launch {
        asks.joinAll()
        found.complete(null)
    }
    found.await().also { coroutineContext.cancelChildren() }
}
