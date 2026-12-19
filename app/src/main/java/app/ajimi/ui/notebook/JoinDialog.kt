package app.ajimi.ui.notebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.sync.SyncFailure
import app.ajimi.data.sync.SyncRunner
import app.ajimi.domain.notebook.Invitation
import app.ajimi.ui.screens.message
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class JoinState(val busy: Boolean = false, val failure: SyncFailure? = null)

@HiltViewModel
class JoinViewModel @Inject constructor(private val runner: SyncRunner) : ViewModel() {
    private val mutable = MutableStateFlow(JoinState())
    val state: StateFlow<JoinState> = mutable.asStateFlow()

    fun join(invitation: Invitation, onDone: () -> Unit) {
        if (mutable.value.busy) return
        mutable.value = JoinState(busy = true)
        viewModelScope.launch {
            val failure = runner.join(invitation)
            mutable.value = JoinState(failure = failure)
            if (failure == null) {
                onDone()
                runner.run()
            }
        }
    }

    fun reset() {
        mutable.value = JoinState()
    }
}

/**
 * Une invitation ouverte sur un téléphone qui a déjà un carnet : c'est ainsi que les autres membres passent du dossier
 * à Firebase. Un lien peut venir de n'importe où : rien ne se fait sans confirmation.
 */
@Composable
fun JoinDialog(link: String, onClose: () -> Unit, viewModel: JoinViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val invitation = Invitation.parse(link)?.takeIf { it.firebase != null }
    val close = {
        viewModel.reset()
        onClose()
    }
    AlertDialog(
        onDismissRequest = { if (!state.busy) close() },
        title = { Text(stringResource(R.string.join_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (invitation == null) R.string.onboarding_already_member else R.string.join_body))
                invitation?.firebase?.let {
                    Text(stringResource(R.string.join_project), style = MaterialTheme.typography.bodySmall)
                    Text(it.projectId, style = MaterialTheme.typography.titleSmall)
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.failure?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (invitation != null) {
                TextButton(onClick = { viewModel.join(invitation, close) }, enabled = !state.busy) {
                    Text(stringResource(R.string.firebase_connect))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = close, enabled = !state.busy) {
                Text(stringResource(if (invitation == null) R.string.close else R.string.cancel))
            }
        },
    )
}
