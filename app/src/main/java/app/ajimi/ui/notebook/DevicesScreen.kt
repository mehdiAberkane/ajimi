package app.ajimi.ui.notebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.ui.components.InviteDialog
import app.ajimi.ui.screens.message
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Réglages → Téléphones du carnet : qui a accès au carnet en ligne, inviter, retirer (AJI-80). */
@Composable
fun DevicesScreen(viewModel: DevicesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var erasing by rememberSaveable { mutableStateOf(false) }
    var removingMember by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.failure?.let {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(it.message()), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = viewModel::refresh) { Text(stringResource(R.string.devices_retry)) }
            }
        }
        if (state.erased) Text(stringResource(R.string.devices_erased), Modifier.padding(16.dp))
        state.members.forEach { member ->
            MemberItem(
                member,
                enabled = !state.busy,
                onInvite = { viewModel.invite(member.memberId) },
                onRemove = { removing = it },
                onRemoveMember = { removingMember = member.memberId },
            )
            HorizontalDivider()
        }
        if (state.members.isNotEmpty()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.owner) {
                    Button(onClick = viewModel::inviteSomeoneNew, enabled = !state.busy) {
                        Text(stringResource(R.string.devices_invite_new))
                    }
                } else {
                    Text(stringResource(R.string.devices_owner_only), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (state.closing || (state.owner && state.members.isNotEmpty())) {
            HorizontalDivider()
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (state.closing) R.string.devices_closing else R.string.devices_erase_explain))
                OutlinedButton(onClick = { if (state.closing) viewModel.erase() else erasing = true }, enabled = !state.busy) {
                    Text(stringResource(if (state.closing) R.string.devices_erase_finish else R.string.devices_erase))
                }
            }
        }
    }

    if (erasing) {
        AlertDialog(
            onDismissRequest = { erasing = false },
            title = { Text(stringResource(R.string.devices_erase_title)) },
            text = { Text(stringResource(R.string.devices_erase_body)) },
            confirmButton = {
                TextButton(onClick = {
                    erasing = false
                    viewModel.erase()
                }) { Text(stringResource(R.string.devices_erase_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { erasing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    removingMember?.let { memberId ->
        val name = state.members.firstOrNull { it.memberId == memberId }?.name ?: stringResource(R.string.devices_unnamed)
        AlertDialog(
            onDismissRequest = { removingMember = null },
            title = { Text(stringResource(R.string.devices_remove_member_title, name)) },
            text = { Text(stringResource(R.string.devices_remove_member_body)) },
            confirmButton = {
                TextButton(onClick = {
                    removingMember = null
                    viewModel.removeMember(memberId)
                }) { Text(stringResource(R.string.devices_remove_member), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removingMember = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    state.invitation?.let { InviteDialog(it, stringResource(R.string.devices_invite_body), onDismiss = viewModel::closeInvitation) }
    removing?.let { uid ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.devices_remove_title)) },
            text = { Text(stringResource(R.string.devices_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    viewModel.remove(uid)
                }) { Text(stringResource(R.string.devices_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun MemberItem(
    member: MemberDevices,
    enabled: Boolean,
    onInvite: () -> Unit,
    onRemove: (String) -> Unit,
    onRemoveMember: () -> Unit,
) {
    ListItem(
        supportingContent = if (member.devices.isEmpty()) ({ Text(stringResource(R.string.devices_none)) }) else null,
        trailingContent = if (member.canInvite) {
            { TextButton(onClick = onInvite, enabled = enabled) { Text(stringResource(R.string.devices_invite)) } }
        } else {
            null
        },
    ) { Text(member.name ?: stringResource(R.string.devices_unnamed), style = MaterialTheme.typography.titleMedium) }
    member.devices.forEach { device ->
        val added = stringResource(R.string.devices_added, day(device.joinedAt))
        ListItem(
            supportingContent = { DeviceDetails(device, enabled, onRemove = { onRemove(device.uid) }) },
            // Muet, il a un bouton en toutes lettres.
            trailingContent = if (device.removable && !device.silent) {
                {
                    IconButton(onClick = { onRemove(device.uid) }, enabled = enabled) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.devices_remove))
                    }
                }
            } else {
                null
            },
        ) { Text(added) }
    }
    if (member.removable) {
        TextButton(onClick = onRemoveMember, enabled = enabled, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(R.string.devices_remove_member), color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Où il en est de sa lecture, s'il retient le ménage en ligne, et s'il ne sert sans doute plus (AJI-118). */
@Composable
private fun DeviceDetails(device: DeviceRow, enabled: Boolean, onRemove: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (device.isMe) Text(stringResource(R.string.devices_this_one))
        Text(device.seenUntil?.let { stringResource(R.string.devices_seen, day(it)) } ?: stringResource(R.string.devices_never_seen))
        if (device.holdsBack) Text(stringResource(R.string.devices_holds_back), color = MaterialTheme.colorScheme.error)
        if (device.silent) {
            Text(stringResource(if (device.removable) R.string.devices_silent else R.string.devices_silent_ask_owner))
            if (device.removable) {
                OutlinedButton(onClick = onRemove, enabled = enabled) { Text(stringResource(R.string.devices_remove)) }
            }
        }
    }
}

private fun day(at: Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(at.atZone(ZoneId.systemDefault()))
