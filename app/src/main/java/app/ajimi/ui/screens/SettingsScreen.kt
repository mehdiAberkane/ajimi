package app.ajimi.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SettingsContent(state)
}

@Composable
private fun SettingsContent(state: SettingsUiState) {
    Column {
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
        ListItem(supportingContent = { Text(state.versionName) }) {
            Text(stringResource(R.string.settings_version))
        }
    }
}
