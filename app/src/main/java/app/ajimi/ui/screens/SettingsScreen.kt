package app.ajimi.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.update.UpdateManifest

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    updateViewModel: UpdateViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val update by updateViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ListItem(
            supportingContent = {
                Text(
                    stringResource(
                        if (state.notebookConfigured) R.string.settings_notebook_configured
                        else R.string.settings_notebook_not_configured,
                    ),
                )
            },
        ) { Text(stringResource(R.string.settings_notebook)) }
        HorizontalDivider()
        ListItem(supportingContent = { Text(state.versionName) }) {
            Text(stringResource(R.string.settings_version))
        }
        UpdateSection(
            state = update,
            onCheck = updateViewModel::check,
            onInstall = updateViewModel::install,
            onOpenPermission = { context.startActivity(updateViewModel.permissionIntent()) },
        )
    }
}

@Composable
private fun UpdateSection(
    state: UpdateUiState,
    onCheck: () -> Unit,
    onInstall: (UpdateManifest) -> Unit,
    onOpenPermission: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (state) {
            UpdateUiState.Idle -> Unit
            UpdateUiState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            UpdateUiState.UpToDate -> Text(stringResource(R.string.update_up_to_date))
            is UpdateUiState.Available -> {
                Text(
                    stringResource(R.string.update_available, state.manifest.version),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.manifest.notes.isNotBlank()) {
                    Text(state.manifest.notes.trim(), style = MaterialTheme.typography.bodySmall)
                }
                Button(onClick = { onInstall(state.manifest) }) { Text(stringResource(R.string.update_install)) }
            }
            UpdateUiState.NeedsPermission -> {
                Text(stringResource(R.string.update_needs_permission))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenPermission) { Text(stringResource(R.string.update_open_permission)) }
                }
            }
            is UpdateUiState.Downloading -> {
                Text(stringResource(R.string.update_downloading))
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            }
            UpdateUiState.WaitingForUser -> Text(stringResource(R.string.update_waiting_for_user))
            is UpdateUiState.Error -> Text(
                stringResource(
                    when (state.reason) {
                        UpdateError.NETWORK -> R.string.update_error_network
                        UpdateError.INVALID_MANIFEST -> R.string.update_error_manifest
                        UpdateError.CHECKSUM -> R.string.update_error_checksum
                        UpdateError.INSTALL -> R.string.update_error_install
                    },
                ),
                color = MaterialTheme.colorScheme.error,
            )
        }
        val busy = state is UpdateUiState.Checking || state is UpdateUiState.Downloading
        if (!busy && state !is UpdateUiState.Available) {
            OutlinedButton(onClick = onCheck) { Text(stringResource(R.string.update_check)) }
        }
    }
}
