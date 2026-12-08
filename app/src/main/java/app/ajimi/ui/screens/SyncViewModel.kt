package app.ajimi.ui.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.sync.SyncRunner
import app.ajimi.data.sync.SyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SyncUiState(
    val folder: Uri? = null,
    val lastSuccessMillis: Long? = null,
    val status: SyncStatus = SyncStatus.Idle,
)

@HiltViewModel
class SyncViewModel @Inject constructor(private val runner: SyncRunner) : ViewModel() {

    val state: StateFlow<SyncUiState> = combine(runner.folder(), runner.lastSuccess(), runner.status) { folder, last, status ->
        SyncUiState(folder?.let(Uri::parse), last?.toLongOrNull(), status)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncUiState())

    fun onFolderChosen(uri: Uri) {
        viewModelScope.launch {
            runner.setFolder(uri)
            runner.run()
        }
    }

    fun syncNow() {
        viewModelScope.launch { runner.run() }
    }
}
