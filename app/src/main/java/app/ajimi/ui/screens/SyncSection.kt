package app.ajimi.ui.screens

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.sync.SyncStatus

@Composable
fun SyncSection(viewModel: SyncViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.onFolderChosen(uri)
    }
    val folderName = state.folder?.let { DocumentFile.fromTreeUri(context, it)?.name }

    ListItem(
        supportingContent = {
            Text(folderName ?: stringResource(R.string.sync_no_folder))
        },
    ) { Text(stringResource(R.string.sync_folder)) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.folder == null) {
            Text(stringResource(R.string.sync_explain), style = MaterialTheme.typography.bodySmall)
        }
        when (val status = state.status) {
            SyncStatus.Running -> LinearProgressIndicator(Modifier.fillMaxWidth())
            SyncStatus.FolderUnavailable -> Text(
                stringResource(R.string.sync_folder_unavailable),
                color = MaterialTheme.colorScheme.error,
            )
            is SyncStatus.Done -> if (status.report.rejected > 0) {
                Text(
                    pluralStringResource(R.plurals.sync_rejected, status.report.rejected, status.report.rejected),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            SyncStatus.Idle, SyncStatus.NoFolder -> Unit
        }
        state.lastSuccessMillis?.let {
            Text(
                stringResource(R.string.sync_last, DateUtils.getRelativeTimeSpanString(it).toString()),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pickFolder.launch(null) }) {
                Text(stringResource(if (state.folder == null) R.string.sync_choose else R.string.sync_change))
            }
            if (state.folder != null) {
                OutlinedButton(onClick = viewModel::syncNow, enabled = state.status != SyncStatus.Running) {
                    Text(stringResource(R.string.sync_now))
                }
            }
        }
    }
}
