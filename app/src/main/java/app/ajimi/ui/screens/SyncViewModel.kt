package app.ajimi.ui.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.sync.SyncFailure
import app.ajimi.data.sync.SyncRunner
import app.ajimi.data.sync.SyncStatus
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.firebase.FirebaseSyncBackend
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SyncUiState(
    val folder: Uri? = null,
    val onFirebase: Boolean = false,
    val notebookId: String? = null,
    val lastSuccessMillis: Long? = null,
    val status: SyncStatus = SyncStatus.Idle,
    val onlineBytes: Long? = null,
) {
    /** Le gratuit s'arrête à 1 Gio en tout : il faut garder de la place pour le reste, que Firebase ne dit pas. */
    val almostFull: Boolean get() = (onlineBytes ?: 0) >= FirebaseSyncBackend.FREE_BYTES * 8 / 10

    val canUseFirebase: Boolean get() = !onFirebase && notebookId != null
    val configured: Boolean get() = onFirebase || folder != null
}

/** Le passage à Firebase, tant que sa fenêtre est ouverte. */
sealed interface ConnectState {
    data object Closed : ConnectState
    data object Editing : ConnectState
    data object Connecting : ConnectState
    data class Failed(val reason: SyncFailure) : ConnectState
}

@HiltViewModel
class SyncViewModel @Inject constructor(private val runner: SyncRunner, observeStatus: ObserveNotebookStatus) : ViewModel() {

    val state: StateFlow<SyncUiState> = combine(
        runner.folder(),
        runner.onFirebase(),
        observeStatus(),
        runner.lastSuccess(),
        runner.status,
    ) { folder, onFirebase, notebook, last, status ->
        SyncUiState(
            folder?.let(Uri::parse),
            onFirebase,
            (notebook as? NotebookStatus.Configured)?.notebookId,
            last?.toLongOrNull(),
            status,
        )
    }.combine(runner.onlineBytes()) { state, bytes -> state.copy(onlineBytes = bytes) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncUiState())

    private val mutableConnect = MutableStateFlow<ConnectState>(ConnectState.Closed)
    val connectState: StateFlow<ConnectState> = mutableConnect.asStateFlow()

    fun onFolderChosen(uri: Uri) {
        viewModelScope.launch {
            runner.setFolder(uri)
            runner.run()
        }
    }

    fun syncNow() {
        viewModelScope.launch { runner.run() }
    }

    /** Déjà entré dans le carnet en ligne : on y revient. Sinon, la fenêtre demande à quel projet se connecter. */
    fun connect() {
        viewModelScope.launch {
            if (runner.backToFirebase()) runner.run() else mutableConnect.value = ConnectState.Editing
        }
    }

    fun closeConnect() {
        mutableConnect.value = ConnectState.Closed
    }

    fun useFirebase(projectId: String, apiKey: String) {
        mutableConnect.value = ConnectState.Connecting
        viewModelScope.launch {
            val failure = runner.useFirebase(projectId, apiKey)
            mutableConnect.value = failure?.let(ConnectState::Failed) ?: ConnectState.Closed
            if (failure == null) runner.run()
        }
    }

    fun useFolder() {
        viewModelScope.launch {
            runner.useFolder()
            runner.run()
        }
    }
}
