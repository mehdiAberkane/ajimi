package app.ajimi.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.backup.AutoBackupProblem
import app.ajimi.data.backup.AutoBackupState
import app.ajimi.domain.backup.AutoBackup
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** La sauvegarde de chaque semaine (AJI-156). */
@Composable
fun AutoBackupSection(viewModel: AutoBackupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val setup by viewModel.setup.collectAsStateWithLifecycle()
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { viewModel.enable(it) }
    var asking by rememberSaveable { mutableStateOf(false) }
    val busy = setup == AutoBackupSetup.WORKING || state.running

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.auto_backup_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.auto_backup_how, AutoBackup.KEPT))
        if (state.folder != null) Progress(state)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val problem = when (setup) {
            AutoBackupSetup.IDLE, AutoBackupSetup.WORKING -> null
            AutoBackupSetup.SYNC_FOLDER -> R.string.auto_backup_sync_folder
            AutoBackupSetup.PASSPHRASE_LOST -> R.string.auto_backup_passphrase_lost
            AutoBackupSetup.FAILED -> R.string.auto_backup_setup_failed
        }
        problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { asking = true }, enabled = !busy) {
                Text(stringResource(if (state.folder == null) R.string.auto_backup_enable else R.string.auto_backup_change))
            }
            if (state.folder != null) {
                TextButton(onClick = viewModel::disable, enabled = !busy) { Text(stringResource(R.string.auto_backup_disable)) }
            }
        }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = {
                asking = false
                viewModel.forgetPassphrase()
            },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.auto_backup_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.auto_backup_passphrase_hint))
                    NewPassphrase(viewModel, enabled = true)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = false
                        pickFolder.launch(null)
                    },
                    enabled = viewModel.passphraseReady,
                ) { Text(stringResource(R.string.auto_backup_pick_folder)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        asking = false
                        viewModel.forgetPassphrase()
                    },
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun Progress(state: AutoBackupState) {
    val context = LocalContext.current
    val folder = remember(state.folder) {
        state.folder?.let { runCatching { DocumentFile.fromTreeUri(context, it)?.name }.getOrNull() }
    }
    folder?.let { Text(stringResource(R.string.auto_backup_folder, it)) }
    val last = state.last
    Text(if (last == null) stringResource(R.string.auto_backup_none) else stringResource(R.string.auto_backup_last, formatMoment(last)))
    if (last != null && state.missingPhotos > 0) {
        Text(stringResource(R.string.auto_backup_missing_photos, state.missingPhotos), color = MaterialTheme.colorScheme.error)
    }
    if (state.isLate(System.currentTimeMillis())) {
        Text(stringResource(R.string.auto_backup_late), color = MaterialTheme.colorScheme.error)
    }
    when (state.problem) {
        null -> Unit
        AutoBackupProblem.FOLDER -> Text(stringResource(R.string.auto_backup_folder_problem), color = MaterialTheme.colorScheme.error)
        AutoBackupProblem.KEY -> Text(stringResource(R.string.auto_backup_key_problem), color = MaterialTheme.colorScheme.error)
    }
}

/** Dans les Réglages, à la place de l'explication, quand la sauvegarde automatique ne se fait plus. */
@Composable
fun BackupSummary(viewModel: AutoBackupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val last = state.last
    when {
        state.isLate(System.currentTimeMillis()) -> Text(stringResource(R.string.auto_backup_late), color = MaterialTheme.colorScheme.error)
        last != null -> Text(stringResource(R.string.auto_backup_last, formatMoment(last)))
        else -> Text(stringResource(R.string.backup_explain))
    }
}

private fun formatMoment(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
