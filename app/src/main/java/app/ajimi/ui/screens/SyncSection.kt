package app.ajimi.ui.screens

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.sync.SyncFailure
import app.ajimi.data.sync.SyncStatus

@Composable
fun SyncSection(viewModel: SyncViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connect by viewModel.connectState.collectAsStateWithLifecycle()
    var leaving by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.onFolderChosen(uri)
    }

    if (state.onFirebase) {
        ListItem(supportingContent = { Text(stringResource(R.string.firebase_explain)) }) {
            Text(stringResource(R.string.firebase_title))
        }
    } else {
        val folderName = state.folder?.let { DocumentFile.fromTreeUri(context, it)?.name }
        ListItem(supportingContent = { Text(folderName ?: stringResource(R.string.sync_no_folder)) }) {
            Text(stringResource(R.string.sync_folder))
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!state.configured) {
            Text(stringResource(R.string.sync_explain), style = MaterialTheme.typography.bodySmall)
        }
        SyncStatusMessages(state.status)
        state.lastSuccessMillis?.let {
            Text(
                stringResource(R.string.sync_last, DateUtils.getRelativeTimeSpanString(it).toString()),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        state.onlineBytes?.let {
            Text(
                stringResource(
                    if (state.almostFull) R.string.firebase_almost_full else R.string.firebase_space,
                    Formatter.formatShortFileSize(context, it),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (state.almostFull) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        }
        val idle = state.status != SyncStatus.Running
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!state.onFirebase) {
                OutlinedButton(onClick = { pickFolder.launch(null) }) {
                    Text(stringResource(if (state.folder == null) R.string.sync_choose else R.string.sync_change))
                }
            }
            if (state.configured) {
                OutlinedButton(onClick = viewModel::syncNow, enabled = idle) { Text(stringResource(R.string.sync_now)) }
            }
            if (state.canUseFirebase) {
                OutlinedButton(onClick = viewModel::connect, enabled = idle) { Text(stringResource(R.string.firebase_use)) }
            }
            if (state.onFirebase) {
                OutlinedButton(onClick = { leaving = true }, enabled = idle) { Text(stringResource(R.string.firebase_leave)) }
            }
        }
    }

    val notebookId = state.notebookId
    if (connect != ConnectState.Closed && notebookId != null) {
        FirebaseDialog(notebookId, connect, onConnect = viewModel::useFirebase, onDismiss = viewModel::closeConnect)
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.firebase_leave)) },
            text = { Text(stringResource(R.string.firebase_leave_explain)) },
            confirmButton = {
                TextButton(onClick = {
                    leaving = false
                    viewModel.useFolder()
                }) { Text(stringResource(R.string.firebase_leave)) }
            },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SyncStatusMessages(status: SyncStatus) {
    when (status) {
        SyncStatus.Running -> LinearProgressIndicator(Modifier.fillMaxWidth())
        is SyncStatus.Failed -> Text(stringResource(status.reason.message()), color = MaterialTheme.colorScheme.error)
        is SyncStatus.Done -> {
            if (status.absent.isNotEmpty()) {
                Text(stringResource(R.string.sync_absent, status.absent.joinToString()))
            }
            CountMessage(R.plurals.sync_rejected, status.report.rejected)
            CountMessage(R.plurals.sync_held, status.report.held)
            CountMessage(R.plurals.sync_photos_refused, status.photosRefused)
            CountMessage(R.plurals.sync_newer, status.newer)
        }
        SyncStatus.Idle, SyncStatus.NoTransport -> Unit
    }
}

@Composable
private fun CountMessage(message: Int, count: Int) {
    if (count > 0) Text(pluralStringResource(message, count, count), color = MaterialTheme.colorScheme.error)
}

internal fun SyncFailure.message(): Int = when (this) {
    SyncFailure.FOLDER -> R.string.sync_folder_unavailable
    SyncFailure.NETWORK -> R.string.firebase_error_network
    SyncFailure.QUOTA -> R.string.firebase_error_quota
    SyncFailure.REMOVED -> R.string.firebase_error_removed
    SyncFailure.ACCOUNT_LOST -> R.string.firebase_error_account
    SyncFailure.SETUP -> R.string.firebase_error_setup
    SyncFailure.UPDATE_NEEDED -> R.string.firebase_error_update
    SyncFailure.NOT_ALLOWED -> R.string.firebase_error_not_allowed
    SyncFailure.INVALID_CONFIG -> R.string.firebase_error_config
    SyncFailure.INVITATION -> R.string.firebase_error_invitation
    SyncFailure.WRONG_KEY -> R.string.firebase_error_key
    SyncFailure.OTHER_MEMBER -> R.string.firebase_error_other_member
    SyncFailure.OTHER_PROJECT -> R.string.firebase_error_other_project
    SyncFailure.UNPROVEN -> R.string.firebase_error_unproven
    SyncFailure.CLOSING -> R.string.firebase_error_closing
    SyncFailure.TOO_LARGE -> R.string.firebase_error_too_large
}
