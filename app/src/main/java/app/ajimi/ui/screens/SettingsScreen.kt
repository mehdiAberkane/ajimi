package app.ajimi.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.outing.OutingReminderWorker
import app.ajimi.domain.notebook.MemberName
import app.ajimi.ui.backup.BackupSummary
import app.ajimi.ui.components.InviteDialog
import app.ajimi.update.UpdateManifest

@Composable
fun SettingsScreen(
    onPeople: () -> Unit,
    onCuisines: () -> Unit,
    onLists: () -> Unit,
    onDuplicates: () -> Unit,
    onTrash: () -> Unit,
    onImport: () -> Unit,
    onStats: () -> Unit,
    onMemories: () -> Unit,
    onAchievements: () -> Unit,
    onBackup: () -> Unit,
    onDevices: () -> Unit,
    onAppearance: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    updateViewModel: UpdateViewModel = hiltViewModel(),
    syncViewModel: SyncViewModel = hiltViewModel(),
    placesViewModel: PlacesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val update by updateViewModel.state.collectAsStateWithLifecycle()
    val sync by syncViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var renaming by rememberSaveable { mutableStateOf(false) }
    var inviting by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ListItem(
            supportingContent = { Text(state.myName) },
            trailingContent = {
                TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.settings_rename)) }
            },
        ) { Text(stringResource(R.string.settings_you)) }
        ListItem(
            supportingContent = {
                Text(state.otherMembers.joinToString().ifEmpty { stringResource(R.string.settings_no_other_member) })
            },
        ) { Text(stringResource(R.string.settings_members)) }
        if (sync.onFirebase) {
            ListItem(
                supportingContent = { Text(stringResource(R.string.devices_explain)) },
                modifier = Modifier.clickable(onClick = onDevices),
            ) { Text(stringResource(R.string.devices_title)) }
        } else if (state.invitationLink != null) {
            Row(Modifier.padding(horizontal = 16.dp)) {
                OutlinedButton(onClick = { inviting = true }) { Text(stringResource(R.string.settings_invite)) }
            }
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))
        ListItem(
            supportingContent = { Text(stringResource(R.string.appearance_explain)) },
            modifier = Modifier.clickable(onClick = onAppearance),
        ) { Text(stringResource(R.string.appearance_title)) }
        NotifyChangesItem(viewModel)
        FollowUpItem(viewModel)
        LongTimeItem(viewModel)
        YearsAgoItem(viewModel)
        AchievementsItem(viewModel)
        ListItem(
            supportingContent = { Text(stringResource(R.string.people_explain)) },
            modifier = Modifier.clickable(onClick = onPeople),
        ) { Text(stringResource(R.string.people_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.cuisines_explain)) },
            modifier = Modifier.clickable(onClick = onCuisines),
        ) { Text(stringResource(R.string.cuisines_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.lists_explain)) },
            modifier = Modifier.clickable(onClick = onLists),
        ) { Text(stringResource(R.string.lists_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.memories_explain)) },
            modifier = Modifier.clickable(onClick = onMemories),
        ) { Text(stringResource(R.string.memories_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.stats_explain)) },
            modifier = Modifier.clickable(onClick = onStats),
        ) { Text(stringResource(R.string.stats_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.achievements_explain)) },
            modifier = Modifier.clickable(onClick = onAchievements),
        ) { Text(stringResource(R.string.achievements_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.takeout_explain)) },
            modifier = Modifier.clickable(onClick = onImport),
        ) { Text(stringResource(R.string.takeout_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.duplicates_explain)) },
            modifier = Modifier.clickable(onClick = onDuplicates),
        ) { Text(stringResource(R.string.duplicates_title)) }
        ListItem(
            supportingContent = { Text(stringResource(R.string.trash_explain)) },
            modifier = Modifier.clickable(onClick = onTrash),
        ) { Text(stringResource(R.string.trash_title)) }
        ListItem(
            supportingContent = { BackupSummary() },
            modifier = Modifier.clickable(onClick = onBackup),
        ) { Text(stringResource(R.string.backup_title)) }
        PlacesSection(placesViewModel)
        HorizontalDivider()
        SyncSection(syncViewModel)
        HorizontalDivider(Modifier.padding(top = 8.dp))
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

    if (renaming) {
        RenameDialog(
            initial = state.myName,
            onSave = { name -> viewModel.rename(name) { ok -> if (ok) renaming = false } },
            onDismiss = { renaming = false },
        )
    }
    val link = state.invitationLink
    if (inviting && link != null) {
        InviteDialog(link, stringResource(R.string.settings_invite_body), onDismiss = { inviting = false })
    }
}

@Composable
private fun RenameDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MemberName.MAX_LENGTH + 10) },
                isError = MemberName.clean(name) == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = MemberName.clean(name) != null) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun UpdateSection(state: UpdateUiState, onCheck: () -> Unit, onInstall: (UpdateManifest) -> Unit, onOpenPermission: () -> Unit) {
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

/** « Prévenir des changements » : l'activer demande l'autorisation des notifications si besoin. */
@Composable
private fun NotifyChangesItem(viewModel: SettingsViewModel) {
    val enabled by viewModel.notifyChanges.collectAsStateWithLifecycle()
    NotificationSwitch(R.string.notify_changes_title, R.string.notify_changes_explain, enabled, viewModel::setNotifyChanges)
}

/** « C'était comment ? » (AJI-96). */
@Composable
private fun FollowUpItem(viewModel: SettingsViewModel) {
    val enabled by viewModel.followUp.collectAsStateWithLifecycle()
    NotificationSwitch(R.string.follow_up_title, R.string.follow_up_explain, enabled, viewModel::setFollowUp)
}

/** « Rappels “ça fait longtemps” » (AJI-24). */
@Composable
private fun LongTimeItem(viewModel: SettingsViewModel) {
    val enabled by viewModel.longTime.collectAsStateWithLifecycle()
    NotificationSwitch(R.string.long_time_setting, R.string.long_time_setting_explain, enabled, viewModel::setLongTime)
}

/** « Il y a un an » (AJI-159). */
@Composable
private fun YearsAgoItem(viewModel: SettingsViewModel) {
    val enabled by viewModel.yearsAgo.collectAsStateWithLifecycle()
    NotificationSwitch(R.string.years_ago_setting, R.string.years_ago_explain, enabled, viewModel::setYearsAgo)
}

/** « Nouveaux succès » (AJI-58). */
@Composable
private fun AchievementsItem(viewModel: SettingsViewModel) {
    val enabled by viewModel.notifyAchievements.collectAsStateWithLifecycle()
    NotificationSwitch(R.string.achievement_setting, R.string.achievement_setting_explain, enabled, viewModel::setNotifyAchievements)
}

/** Un réglage de notification : l'activer demande l'autorisation des notifications si besoin. */
@Composable
private fun NotificationSwitch(title: Int, explain: Int, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> onChange(granted) }
    fun toggle(on: Boolean) {
        val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !OutingReminderWorker.canNotify(context)
        if (needsPermission) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else onChange(on)
    }
    ListItem(
        supportingContent = { Text(stringResource(explain)) },
        trailingContent = { Switch(checked = enabled, onCheckedChange = ::toggle) },
        modifier = Modifier.clickable { toggle(!enabled) },
    ) { Text(stringResource(title)) }
}
