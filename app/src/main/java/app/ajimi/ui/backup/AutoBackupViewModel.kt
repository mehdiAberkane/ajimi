package app.ajimi.ui.backup

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.backup.AutoBackupState
import app.ajimi.data.backup.AutoBackups
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Où en est l'activation. */
enum class AutoBackupSetup { IDLE, WORKING, SYNC_FOLDER, PASSPHRASE_LOST, FAILED }

@HiltViewModel
class AutoBackupViewModel @Inject constructor(@param:ApplicationContext private val context: Context, private val backups: AutoBackups) :
    ViewModel(),
    PassphraseForm by PassphraseInMemory() {

    val state: StateFlow<AutoBackupState> = backups.state

    private val mutableSetup = MutableStateFlow(AutoBackupSetup.IDLE)
    val setup: StateFlow<AutoBackupSetup> = mutableSetup.asStateFlow()

    /** @param folder `null` si l'utilisateur a renoncé. */
    fun enable(folder: Uri?) {
        if (folder == null || mutableSetup.value == AutoBackupSetup.WORKING) return
        // Android a fermé l'app pendant le choix du dossier : la phrase, jamais enregistrée, est perdue.
        if (!passphraseReady) {
            mutableSetup.value = AutoBackupSetup.PASSPHRASE_LOST
            return
        }
        mutableSetup.value = AutoBackupSetup.WORKING
        viewModelScope.launch {
            mutableSetup.value = when {
                backups.isSyncFolder(folder) -> AutoBackupSetup.SYNC_FOLDER
                runCatching { backups.enable(folder, passphrase) }.isFailure -> AutoBackupSetup.FAILED
                else -> {
                    forgetPassphrase()
                    AutoBackups.schedule(context)
                    AutoBackupSetup.IDLE
                }
            }
        }
    }

    fun disable() {
        AutoBackups.cancel(context)
        viewModelScope.launch { backups.disable() }
    }
}
