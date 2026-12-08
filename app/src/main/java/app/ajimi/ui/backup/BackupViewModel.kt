package app.ajimi.ui.backup

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.backup.BackupExport
import app.ajimi.data.backup.BackupExporter
import app.ajimi.data.backup.BackupImporter
import app.ajimi.data.backup.BackupRestore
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
    data object Failed : BackupState
}

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val exporter: BackupExporter,
    private val importer: BackupImporter,
) : ViewModel() {

    private val mutable = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = mutable.asStateFlow()

    private val busy get() = mutable.value is BackupState.Exporting || mutable.value is BackupState.Restoring

    fun fileName(today: LocalDate = LocalDate.now()) = "ajimi-sauvegarde-$today.zip"

    fun export(target: Uri?) {
        if (target == null || busy) return
        mutable.value = BackupState.Exporting
        viewModelScope.launch {
            mutable.value = runCatching { exporter.export(target) }
                .fold({ BackupState.Exported(it) }, { BackupState.Failed })
        }
    }

    fun restore(source: Uri?) {
        if (source == null || busy) return
        mutable.value = BackupState.Restoring(0)
        viewModelScope.launch {
            mutable.value = runCatching { importer.restore(source) { mutable.value = BackupState.Restoring(it) } }
                .fold({ BackupState.Restored(it) }, { BackupState.Failed })
        }
    }
}
