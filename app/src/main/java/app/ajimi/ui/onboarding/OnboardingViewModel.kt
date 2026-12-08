package app.ajimi.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.NotebookSetup
import app.ajimi.domain.notebook.Invitation
import app.ajimi.domain.notebook.MemberName
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingState(
    val name: String = "",
    val joining: Boolean = false,
    val invitation: String = "",
    val busy: Boolean = false,
    val nameError: Boolean = false,
    val invitationError: Boolean = false,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val setup: NotebookSetup) : ViewModel() {

    private val mutable = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = mutable.asStateFlow()

    fun onName(value: String) = mutable.update { it.copy(name = value.take(MemberName.MAX_LENGTH + 10), nameError = false) }
    fun onInvitation(value: String) = mutable.update { it.copy(invitation = value.take(200), invitationError = false) }
    fun onJoining(joining: Boolean) = mutable.update { it.copy(joining = joining) }

    /** Une invitation reçue par le lien `ajimi://join` (QR code scanné avec l'appareil photo). */
    fun prefill(invitation: String) = mutable.update { it.copy(joining = true, invitation = invitation, invitationError = false) }

    fun submit() {
        val current = mutable.value
        if (current.busy) return
        val nameOk = MemberName.clean(current.name) != null
        val notebookId = if (current.joining) Invitation.parse(current.invitation) else null
        val invitationOk = !current.joining || notebookId != null
        mutable.update { it.copy(nameError = !nameOk, invitationError = !invitationOk) }
        if (!nameOk || !invitationOk) return

        mutable.update { it.copy(busy = true) }
        viewModelScope.launch {
            if (notebookId != null) setup.join(notebookId, current.name) else setup.create(current.name)
            // L'écran disparaît dès que le carnet est configuré : l'état racine bascule tout seul.
            mutable.update { it.copy(busy = false) }
        }
    }
}
