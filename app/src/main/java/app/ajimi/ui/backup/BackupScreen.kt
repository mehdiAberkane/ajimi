package app.ajimi.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.backup.BackupRestore
import app.ajimi.data.sync.OnlineRestore
import app.ajimi.sync.crypto.PassphraseFile
import app.ajimi.ui.components.SecureScreen
import app.ajimi.ui.screens.message

private val BACKUP_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")

@Composable
fun BackupScreen(viewModel: BackupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val createZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        viewModel.export(it, encrypted = false)
    }
    val createSealed = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        viewModel.export(it, encrypted = true)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { viewModel.restore(it) }
    var encrypt by rememberSaveable { mutableStateOf(true) }
    val busy = state is BackupState.Exporting || state is BackupState.Restoring

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.backup_export_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.backup_export_how))
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = encrypt, enabled = !busy, role = Role.Switch) { encrypt = it },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.backup_encrypt), Modifier.weight(1f))
            Switch(checked = encrypt, onCheckedChange = null, enabled = !busy)
        }
        if (encrypt) NewPassphrase(viewModel, enabled = !busy)
        Text(
            stringResource(if (encrypt) R.string.backup_encrypted_hint else R.string.backup_not_encrypted),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = { (if (encrypt) createSealed else createZip).launch(viewModel.fileName(encrypt)) },
            enabled = !busy && (!encrypt || viewModel.passphraseReady),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.backup_export))
        }
        HorizontalDivider()
        AutoBackupSection()
        HorizontalDivider()
        Text(stringResource(R.string.backup_restore_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.backup_restore_how))
        OutlinedButton(onClick = { open.launch(BACKUP_TYPES) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.backup_restore))
        }
        Status(state)
    }
    UnlockDialog(state, viewModel)
    ConfirmRestoreDialog(state, viewModel)
}

/** Sur un téléphone sans carnet (AJI-81) : celui de la sauvegarde devient le sien. */
@Composable
fun RestoreOnNewPhone(viewModel: BackupViewModel, enabled: Boolean) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { viewModel.restoreFromWelcome(it) }
    TextButton(
        onClick = { open.launch(BACKUP_TYPES) },
        enabled = enabled && state !is BackupState.Restoring,
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.onboarding_restore)) }
    Status(state)
    UnlockDialog(state, viewModel)
}

/** La suite, quand le carnet restauré a pris la place de l'accueil. */
@Composable
fun RestoreOutcome(viewModel: BackupViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state == BackupState.Idle || !viewModel.fromWelcome) return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.backup_restore_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Status(state) } },
        confirmButton = {
            TextButton(onClick = viewModel::cancelRestore, enabled = state !is BackupState.Restoring) { Text(stringResource(R.string.ok)) }
        },
    )
}

@Composable
private fun UnlockDialog(state: BackupState, viewModel: BackupViewModel) {
    (state as? BackupState.Locked)?.let { locked ->
        AskPassphrase(locked.wrong, onDismiss = viewModel::cancelRestore) { viewModel.restore(locked.source, it) }
    }
}

@Composable
private fun ConfirmRestoreDialog(state: BackupState, viewModel: BackupViewModel) {
    val confirming = state as? BackupState.Confirming ?: return
    val changes = confirming.changes
    AlertDialog(
        onDismissRequest = viewModel::cancelRestore,
        title = { Text(stringResource(R.string.backup_confirm_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        R.string.backup_confirm_counts,
                        changes.added,
                        changes.changed,
                        changes.deleted,
                        changes.deletedRestaurants,
                    ),
                )
                if (changes.later > 0) Text(stringResource(R.string.backup_confirm_later, changes.later))
                Text(stringResource(R.string.backup_confirm_why))
            }
        },
        confirmButton = {
            TextButton(onClick = { viewModel.restore(confirming.source, confirmed = true) }) {
                Text(stringResource(R.string.backup_confirm_yes))
            }
        },
        dismissButton = { TextButton(onClick = viewModel::cancelRestore) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun NewPassphrase(viewModel: PassphraseForm, enabled: Boolean) {
    val tooShort = viewModel.passphrase.isNotEmpty() && !PassphraseFile.isLongEnough(viewModel.passphrase)
    val different = viewModel.repeated.isNotEmpty() && !tooShort && !viewModel.passphraseReady
    PassphraseField(
        viewModel.passphrase,
        { viewModel.passphrase = it },
        stringResource(R.string.backup_passphrase),
        if (tooShort) stringResource(R.string.backup_passphrase_short, PassphraseFile.MIN_LENGTH) else null,
        enabled,
    )
    PassphraseField(
        viewModel.repeated,
        { viewModel.repeated = it },
        stringResource(R.string.backup_passphrase_repeat),
        if (different) stringResource(R.string.backup_passphrase_different) else null,
        enabled,
    )
}

@Composable
private fun AskPassphrase(wrong: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Pas « rememberSaveable » : la phrase n'est jamais écrite sur le disque.
    var phrase by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.backup_locked_title)) },
        text = {
            PassphraseField(
                phrase,
                { phrase = it },
                stringResource(R.string.backup_passphrase),
                if (wrong) stringResource(R.string.backup_passphrase_wrong) else null,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(phrase) }, enabled = phrase.isNotBlank()) { Text(stringResource(R.string.backup_unlock)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PassphraseField(value: String, onValueChange: (String) -> Unit, label: String, error: String?, enabled: Boolean = true) {
    var visible by remember { mutableStateOf(false) }
    if (visible) SecureScreen()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        // Clavier « mot de passe » : il n'apprend pas ce qu'on y tape.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            TextButton(onClick = { visible = !visible }) {
                Text(stringResource(if (visible) R.string.backup_passphrase_hide else R.string.backup_passphrase_show))
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun Status(state: BackupState) {
    when (state) {
        BackupState.Idle, is BackupState.Locked, is BackupState.Confirming -> Unit
        BackupState.PassphraseForgotten -> Text(stringResource(R.string.backup_passphrase_lost), color = MaterialTheme.colorScheme.error)
        BackupState.Exporting -> {
            Text(stringResource(R.string.backup_exporting))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is BackupState.Exported -> {
            val export = state.export
            Text(stringResource(R.string.backup_exported, export.restaurants, export.visits, export.photos, export.entries))
            if (export.missingPhotos > 0) {
                Text(stringResource(R.string.backup_missing_photos, export.missingPhotos), color = MaterialTheme.colorScheme.error)
            }
        }
        is BackupState.Restoring -> {
            Text(stringResource(R.string.backup_restoring, state.done))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is BackupState.Restored -> when (val result = state.result) {
            is BackupRestore.Done -> {
                val title = if (result.complete) R.string.backup_restored else R.string.backup_restored_partly
                Text(
                    stringResource(title, result.applied, result.duplicates, result.rejected, result.photos) +
                        if (result.badPhotos > 0) "\n" + stringResource(R.string.backup_bad_photos, result.badPhotos) else "",
                    color = if (result.complete) Color.Unspecified else MaterialTheme.colorScheme.error,
                )
                if (result.missingEntries + result.missingPhotos > 0) {
                    Text(stringResource(R.string.backup_restore_missing, result.missingEntries, result.missingPhotos))
                }
                if (result.unusedPhotos > 0) Text(stringResource(R.string.backup_unused_photos, result.unusedPhotos))
                if (result.lowSpace) Text(stringResource(R.string.backup_restore_low_space))
                if (result.cutShort) Text(stringResource(R.string.backup_restore_cut))
                when (val online = result.online) {
                    null -> Unit
                    OnlineRestore.Back -> Text(stringResource(R.string.backup_online_back))
                    is OnlineRestore.Failed -> Text(
                        stringResource(R.string.backup_online_failed) + "\n" + stringResource(online.reason.message()),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            BackupRestore.NotABackup -> Text(stringResource(R.string.backup_not_a_backup), color = MaterialTheme.colorScheme.error)
            BackupRestore.Damaged -> Text(stringResource(R.string.backup_damaged), color = MaterialTheme.colorScheme.error)
            BackupRestore.NewerVersion -> Text(stringResource(R.string.backup_newer), color = MaterialTheme.colorScheme.error)
            is BackupRestore.NeedsPassphrase, is BackupRestore.NeedsConfirmation -> Unit
            BackupRestore.UnknownMember -> Text(stringResource(R.string.backup_unknown_member), color = MaterialTheme.colorScheme.error)
            BackupRestore.OtherNotebook -> Text(stringResource(R.string.backup_other_notebook), color = MaterialTheme.colorScheme.error)
        }
        BackupState.Failed -> Text(stringResource(R.string.backup_failed), color = MaterialTheme.colorScheme.error)
    }
}
