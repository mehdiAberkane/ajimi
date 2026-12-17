package app.ajimi.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.ajimi.R

/** Le propriétaire relie son carnet à son projet Firebase (AJI-72). Rien ne part avant « Se connecter ». */
@Composable
internal fun FirebaseDialog(notebookId: String, state: ConnectState, onConnect: (String, String) -> Unit, onDismiss: () -> Unit) {
    var projectId by rememberSaveable { mutableStateOf("") }
    var apiKey by rememberSaveable { mutableStateOf("") }
    val connecting = state == ConnectState.Connecting
    AlertDialog(
        onDismissRequest = { if (!connecting) onDismiss() },
        title = { Text(stringResource(R.string.firebase_use)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.firebase_use_explain))
                Text(stringResource(R.string.firebase_opening))
                SelectionContainer { Text(notebookId, style = MaterialTheme.typography.bodySmall) }
                ConfigField(projectId, { projectId = it }, R.string.firebase_project, !connecting)
                ConfigField(apiKey, { apiKey = it }, R.string.firebase_api_key, !connecting)
                if (connecting) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state is ConnectState.Failed) {
                    Text(stringResource(state.reason.message()), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConnect(projectId, apiKey) },
                enabled = !connecting && projectId.isNotBlank() && apiKey.isNotBlank(),
            ) { Text(stringResource(R.string.firebase_connect)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !connecting) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ConfigField(value: String, onChange: (String) -> Unit, label: Int, enabled: Boolean) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(120)) },
        label = { Text(stringResource(label)) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
