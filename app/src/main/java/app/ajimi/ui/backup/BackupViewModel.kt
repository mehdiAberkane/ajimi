package app.ajimi.ui.backup

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.backup.BackupExport
import app.ajimi.data.backup.BackupExporter
import app.ajimi.data.backup.BackupImporter
import app.ajimi.data.backup.BackupRestore
import app.ajimi.domain.backup.RestoreChanges
import app.ajimi.sync.crypto.PassphraseFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
class BackupViewModel @Inject constructor(private val exporter: BackupExporter, private val importer: BackupImporter) : ViewModel() {

    private val mutable = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = mutable.asStateFlow()

    private val busy get() = mutable.value is BackupState.Exporting || mutable.value is BackupState.Restoring

    /** En mémoire seulement : ni dans l'état sauvegardé de l'écran, ni sur le disque. */
    var passphrase by mutableStateOf("")
    var repeated by mutableStateOf("")
    val passphraseReady get() = PassphraseFile.isLongEnough(passphrase) &&
        PassphraseFile.normalize(passphrase) == PassphraseFile.normalize(repeated)

    fun fileName(encrypted: Boolean, today: LocalDate = LocalDate.now()) = "ajimi-sauvegarde-$today" + if (encrypted) ".ajimi" else ".zip"

    fun export(target: Uri?, encrypted: Boolean) {
        if (target == null || busy) return
        if (encrypted && !passphraseReady) {
            mutable.value = BackupState.PassphraseForgotten
            viewModelScope.launch { exporter.discardIfEmpty(target) }
            return
        }
        val phrase = passphrase.takeIf { encrypted }
        mutable.value = BackupState.Exporting
        viewModelScope.launch {
            mutable.value = runCatching { exporter.export(target, phrase) }
                .onSuccess {
                    passphrase = ""
                    repeated = ""
                }
                .fold({ BackupState.Exported(it) }, { BackupState.Failed })
        }
    }

    fun cancelRestore() {
        mutable.value = BackupState.Idle
    }

    fun restore(source: Uri?, passphrase: String? = null, confirmed: Boolean = false) {
        if (source == null || busy) return
        mutable.value = BackupState.Restoring(0)
        viewModelScope.launch {
            mutable.value = runCatching { importer.restore(source, passphrase, confirmed) { mutable.value = BackupState.Restoring(it) } }
                .fold(
                    {
                        when (it) {
                            is BackupRestore.NeedsPassphrase -> BackupState.Locked(source, it.wrong)
                            is BackupRestore.NeedsConfirmation -> BackupState.Confirming(source, it.changes)
                            else -> BackupState.Restored(it)
                        }
                    },
                    { BackupState.Failed },
                )
        }
    }
}
