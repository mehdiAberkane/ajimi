package app.ajimi.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.places.AndroidApp
import app.ajimi.data.places.PlaceIdSearch

/** Le réglage de la clé Google Places (AJI-104). */
@Composable
internal fun PlacesSection(viewModel: PlacesViewModel) {
    val isSet by viewModel.isSet.collectAsStateWithLifecycle()
    val dialog by viewModel.dialog.collectAsStateWithLifecycle()
    ListItem(
        supportingContent = {
            Text(stringResource(if (isSet == true) R.string.places_key_set else R.string.places_key_none))
        },
        modifier = Modifier.clickable(onClick = viewModel::open),
    ) { Text(stringResource(R.string.places_title)) }
    if (isSet == true) PlaceIdItem(viewModel)
    if (dialog != PlacesKeyDialog.Closed) {
        PlacesKeyDialog(
            state = dialog,
            isSet = isSet == true,
            app = viewModel.app,
            onSave = viewModel::save,
            onClear = viewModel::clear,
            onDismiss = viewModel::close,
        )
    }
}

/** Retrouver le Place ID des fiches, par lots (AJI-105). */
@Composable
private fun PlaceIdItem(viewModel: PlacesViewModel) {
    val counts by viewModel.counts.collectAsStateWithLifecycle()
    val run by viewModel.run.collectAsStateWithLifecycle()
    ListItem(
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(pluralStringResource(R.plurals.places_remaining, counts.remaining, counts.remaining))
                if (counts.unresolved > 0) {
                    Text(pluralStringResource(R.plurals.places_unresolved, counts.unresolved, counts.unresolved))
                    if (!run.running) {
                        TextButton(onClick = viewModel::retryUnresolved) { Text(stringResource(R.string.places_retry)) }
                    }
                }
                if (run.running) {
                    Text(stringResource(R.string.places_progress, run.done, run.total))
                    LinearProgressIndicator(progress = {
                        if (run.total ==
                            0
                        ) {
                            0f
                        } else {
                            run.done.toFloat() / run.total
                        }
                    }, Modifier.fillMaxWidth())
                }
                run.last?.takeIf { !run.running }?.let { last ->
                    Text(pluralStringResource(R.plurals.places_found, last.found, last.found))
                    if (last.later > 0) Text(pluralStringResource(R.plurals.places_later, last.later, last.later))
                }
                run.failure?.takeIf { !run.running }?.let { failure ->
                    Text(stringResource(problemOf(failure).message), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        trailingContent = {
            if (run.running) {
                TextButton(onClick = viewModel::stopFinding) { Text(stringResource(R.string.places_stop)) }
            } else {
                TextButton(onClick = viewModel::findPlaces, enabled = counts.remaining > 0) {
                    Text(stringResource(R.string.places_find, PlaceIdSearch.BATCH))
                }
            }
        },
    ) { Text(stringResource(R.string.places_find_title)) }
}

@Composable
private fun PlacesKeyDialog(
    state: PlacesKeyDialog,
    isSet: Boolean,
    app: AndroidApp?,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Pas de rememberSaveable : la clé ne doit pas finir dans l'état sauvegardé de l'écran.
    var key by remember { mutableStateOf("") }
    val checking = state == PlacesKeyDialog.Checking
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.places_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.places_explain))
                if (app != null) {
                    Text(stringResource(R.string.places_app_identity))
                    SelectionContainer {
                        Text("${app.packageName}\n${app.certFingerprint}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.take(80) },
                    label = { Text(stringResource(if (isSet) R.string.places_key_replace else R.string.places_key_field)) },
                    enabled = !checking,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state is PlacesKeyDialog.Failed) Text(stringResource(state.problem.message), color = MaterialTheme.colorScheme.error)
                if (isSet) {
                    TextButton(onClick = onClear, enabled = !checking) { Text(stringResource(R.string.places_key_clear)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(key) }, enabled = !checking && key.isNotBlank()) {
                Text(stringResource(R.string.places_key_check))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !checking) { Text(stringResource(R.string.cancel)) } },
    )
}
