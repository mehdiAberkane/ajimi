package app.ajimi.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.backup.BackupRestore

private val BACKUP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")

@Composable
fun BackupScreen(viewModel: BackupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip"), viewModel::export)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), viewModel::restore)
    val busy = state is BackupState.Exporting || state is BackupState.Restoring

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.backup_export_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.backup_export_how))
        Button(onClick = { create.launch(viewModel.fileName()) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.backup_export))
        }
        Text(
            stringResource(R.string.backup_not_encrypted),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()
        Text(stringResource(R.string.backup_restore_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.backup_restore_how))
        OutlinedButton(onClick = { open.launch(BACKUP_TYPES) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.backup_restore))
        }
        Status(state)
    }
}

@Composable
private fun Status(state: BackupState) {
    when (state) {
        BackupState.Idle -> Unit
        BackupState.Exporting -> {
            Text(stringResource(R.string.backup_exporting))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is BackupState.Exported -> Text(
            stringResource(
                R.string.backup_exported,
                state.export.restaurants,
                state.export.visits,
                state.export.photos,
                state.export.entries,
            ),
        )
        is BackupState.Restoring -> {
            Text(stringResource(R.string.backup_restoring, state.done))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is BackupState.Restored -> when (val result = state.result) {
            is BackupRestore.Done -> Text(
                stringResource(R.string.backup_restored, result.applied, result.duplicates, result.rejected, result.photos) +
                    if (result.badPhotos > 0) "\n" + stringResource(R.string.backup_bad_photos, result.badPhotos) else "",
            )
            BackupRestore.NotABackup -> Text(stringResource(R.string.backup_not_a_backup), color = MaterialTheme.colorScheme.error)
            BackupRestore.OtherNotebook -> Text(stringResource(R.string.backup_other_notebook), color = MaterialTheme.colorScheme.error)
        }
        BackupState.Failed -> Text(stringResource(R.string.backup_failed), color = MaterialTheme.colorScheme.error)
    }
}
