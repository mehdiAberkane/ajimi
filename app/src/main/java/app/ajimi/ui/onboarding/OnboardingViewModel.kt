package app.ajimi.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.NotebookSetup
import app.ajimi.data.sync.SyncFailure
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
    /** Ce qui a empêché d'entrer dans le carnet en ligne. */
    val failure: SyncFailure? = null,
) {
    /** L'invitation est pour quelqu'un qui est déjà dans le carnet : son nom y est. */
    val nameKnown: Boolean = joining && Invitation.parse(invitation)?.firebase?.newMember == false
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val setup: NotebookSetup) : ViewModel() {

    private val mutable = MutableStateFlow(OnboardingState())
    val state: StateFlow<OnboardingState> = mutable.asStateFlow()

    fun onName(value: String) = mutable.update { it.copy(name = value.take(MemberName.MAX_LENGTH + 10), nameError = false) }
    fun onInvitation(value: String) =
        mutable.update { it.copy(invitation = value.take(Invitation.MAX_LENGTH), invitationError = false, failure = null) }
    fun onJoining(joining: Boolean) = mutable.update { it.copy(joining = joining, failure = null) }

    /** Une invitation reçue par le lien `ajimi://join` (QR code scanné avec l'appareil photo). */
    fun prefill(invitation: String) =
        mutable.update { it.copy(joining = true, invitation = invitation, invitationError = false, failure = null) }

    fun submit() {
        val current = mutable.value
        if (current.busy) return
        val nameOk = current.nameKnown || MemberName.clean(current.name) != null
        val invitation = if (current.joining) Invitation.parse(current.invitation) else null
        val invitationOk = !current.joining || invitation != null
        mutable.update { it.copy(nameError = !nameOk, invitationError = !invitationOk) }
        if (!nameOk || !invitationOk) return

        mutable.update { it.copy(busy = true, failure = null) }
        viewModelScope.launch {
            val failure = if (invitation != null) {
                setup.join(invitation, current.name)
            } else {
                setup.create(current.name)
                null
            }
            // L'écran disparaît dès que le carnet est configuré : l'état racine bascule tout seul.
            mutable.update { it.copy(busy = false, failure = failure) }
        }
    }
}
