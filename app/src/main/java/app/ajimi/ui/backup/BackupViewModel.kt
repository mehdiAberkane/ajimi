package app.ajimi.ui.backup

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.backup.BackupExport
import app.ajimi.data.backup.BackupRestore
import app.ajimi.domain.backup.RestoreChanges
import app.ajimi.sync.crypto.PassphraseFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

sealed interface BackupState {
    data object Idle : BackupState
    data object Exporting : BackupState
    data class Exported(val export: BackupExport) : BackupState
    data class Restoring(val done: Int) : BackupState
    data class Restored(val result: BackupRestore) : BackupState

    /** [source] est chiffré : il faut sa phrase. */
    data class Locked(val source: Uri, val wrong: Boolean) : BackupState

    /** [source], en clair, change ou supprime des éléments : on montre combien avant de continuer (AJI-123). */
    data class Confirming(val source: Uri, val changes: RestoreChanges) : BackupState

    /** Android a fermé l'app pendant le choix du fichier : la phrase, jamais enregistrée, est perdue. */
    data object PassphraseForgotten : BackupState
    data object Failed : BackupState
}

@HiltViewModel
class BackupViewModel @Inject constructor(private val runs: BackupRuns) : ViewModel() {

    val state: StateFlow<BackupState> = runs.state

    /** Voir [BackupRuns.fromWelcome]. */
    val fromWelcome get() = runs.fromWelcome

    /** En mémoire seulement : ni dans l'état sauvegardé de l'écran, ni sur le disque. */
    var passphrase by mutableStateOf("")
    var repeated by mutableStateOf("")
    val passphraseReady get() = PassphraseFile.isLongEnough(passphrase) &&
        PassphraseFile.normalize(passphrase) == PassphraseFile.normalize(repeated)

    init {
        // Une fois l'export réussi, la phrase n'a plus à rester là ; après un échec, elle sert au nouvel essai.
        viewModelScope.launch {
            state.filterIsInstance<BackupState.Exported>().collect {
                passphrase = ""
                repeated = ""
            }
        }
    }

    fun fileName(encrypted: Boolean, today: LocalDate = LocalDate.now()) = "ajimi-sauvegarde-$today" + if (encrypted) ".ajimi" else ".zip"

    fun export(target: Uri?, encrypted: Boolean) {
        if (target == null || runs.busy) return
        if (encrypted && !passphraseReady) runs.passphraseForgotten(target) else runs.export(target, passphrase.takeIf { encrypted })
    }

    fun cancelRestore() = runs.clear()

    fun restore(source: Uri?, passphrase: String? = null, confirmed: Boolean = false) {
        if (source != null) runs.restore(source, passphrase, confirmed)
    }

    /** Sur un téléphone sans carnet. */
    fun restoreFromWelcome(source: Uri?) {
        if (source == null || runs.busy) return
        runs.fromWelcome = true
        runs.restore(source, passphrase = null, confirmed = false)
    }

    /** L'écran se ferme : son dernier résultat a été vu. Ce qui est en cours continue. */
    override fun onCleared() = runs.clear()
}
