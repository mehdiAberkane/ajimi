package app.ajimi.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.ui.backup.BackupViewModel
import app.ajimi.ui.backup.RestoreOnNewPhone
import app.ajimi.ui.screens.message

@Composable
fun OnboardingScreen(
    pendingInvitation: String?,
    onInvitationConsumed: () -> Unit,
    backup: BackupViewModel,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(pendingInvitation) {
        if (pendingInvitation != null) {
            viewModel.prefill(pendingInvitation)
            onInvitationConsumed()
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .safeDrawingPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.onboarding_body), color = MaterialTheme.colorScheme.onSurfaceVariant)

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !state.joining,
                    onClick = { viewModel.onJoining(false) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text(stringResource(R.string.onboarding_create)) }
                SegmentedButton(
                    selected = state.joining,
                    onClick = { viewModel.onJoining(true) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text(stringResource(R.string.onboarding_join)) }
            }

            if (state.nameKnown) {
                Text(stringResource(R.string.onboarding_name_known))
            } else {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::onName,
                    label = { Text(stringResource(R.string.onboarding_name)) },
                    supportingText = { Text(stringResource(R.string.onboarding_name_help)) },
                    isError = state.nameError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = if (state.joining) ImeAction.Next else ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state.joining) {
                OutlinedTextField(
                    value = state.invitation,
                    onValueChange = viewModel::onInvitation,
                    label = { Text(stringResource(R.string.onboarding_invitation)) },
                    supportingText = {
                        Text(
                            stringResource(
                                if (state.invitationError) {
                                    R.string.onboarding_invitation_error
                                } else {
                                    R.string.onboarding_invitation_help
                                },
                            ),
                        )
                    },
                    isError = state.invitationError,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.failure?.let { Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error) }
            Button(onClick = viewModel::submit, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.joining) R.string.onboarding_join_action else R.string.onboarding_create_action))
            }
            RestoreOnNewPhone(backup, enabled = !state.busy)
        }
    }
}
