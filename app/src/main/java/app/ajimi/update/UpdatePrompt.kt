package app.ajimi.update

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.time.LocalDate

/**
 * La mise à jour proposée d'elle-même au lancement (AJI-176). Tout reste sur ce téléphone, jamais synchronisé.
 * Rien n'est téléchargé ici : seul `latest.json` est lu, par le même [UpdateChecker] que le bouton des réglages.
 * @param published faux pour une version construite sur un PC : elle se croirait toujours en retard.
 */
class UpdatePrompt(context: Context, private val checker: UpdateChecker, private val published: Boolean) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val mutableEnabled = MutableStateFlow(prefs.getBoolean(ENABLED, true))
    private val mutableOffer = MutableStateFlow(if (mutableEnabled.value) remembered() else null)
    private val checking = Mutex()

    /** Le réglage « Vérifier au lancement ». */
    val enabled: StateFlow<Boolean> = mutableEnabled.asStateFlow()

    /** La version à proposer, ou `null`. Retenue d'un lancement à l'autre, puisqu'on ne redemande pas dans la journée. */
    val offer: StateFlow<UpdateManifest?> = mutableOffer.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(ENABLED, value) }
        mutableEnabled.value = value
        mutableOffer.value = if (value) remembered() else null
    }

    /** Une fois par jour au plus. Sans réseau, rien n'est dit, et le prochain lancement réessaie. */
    suspend fun check(today: LocalDate = LocalDate.now()) = checking.withLock {
        if (!published || !enabled.value || prefs.getLong(LAST, NEVER) == today.toEpochDay()) return@withLock
        val found = when (val result = checker.check()) {
            CheckResult.NetworkError -> return@withLock
            is CheckResult.Available -> result.manifest
            CheckResult.UpToDate, CheckResult.InvalidManifest -> null
        }
        prefs.edit {
            putLong(LAST, today.toEpochDay())
            putString(OFFER, found?.let { Json.encodeToString(it) })
        }
        // Coupé pendant la lecture : on ne propose rien.
        if (enabled.value) mutableOffer.value = remembered()
    }

    /** « Plus tard » : cette version n'est plus proposée, la suivante le sera. */
    fun later() {
        val refused = mutableOffer.value ?: return
        prefs.edit { putInt(REFUSED, refused.versionCode) }
        mutableOffer.value = null
    }

    /** Relue avec les mêmes contrôles que sur le réseau ; oubliée une fois installée ou refusée. */
    private fun remembered(): UpdateManifest? = prefs.getString(OFFER, null)?.let(::parseManifest)
        ?.takeIf { checker.isNewer(it) && it.versionCode > prefs.getInt(REFUSED, 0) }

    private companion object {
        const val ENABLED = "check_at_launch"
        const val LAST = "last_check_day"
        const val OFFER = "offer"
        const val REFUSED = "refused_version"
        const val NEVER = Long.MIN_VALUE
    }
}
