package app.ajimi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class RootState { LOADING, NEEDS_SETUP, READY }

@HiltViewModel
class RootViewModel @Inject constructor(observeNotebookStatus: ObserveNotebookStatus) : ViewModel() {

    val state: StateFlow<RootState> = observeNotebookStatus()
        .map { if (it is NotebookStatus.Configured) RootState.READY else RootState.NEEDS_SETUP }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RootState.LOADING)

    private val invitation = MutableStateFlow<String?>(null)

    /** Lien d'invitation reçu (QR code scanné) en attente d'être affiché par l'écran d'accueil. */
    val pendingInvitation: StateFlow<String?> = invitation.asStateFlow()

    fun onInvitationLink(link: String) {
        invitation.value = link
    }

    fun consumeInvitation() {
        invitation.value = null
    }
}
