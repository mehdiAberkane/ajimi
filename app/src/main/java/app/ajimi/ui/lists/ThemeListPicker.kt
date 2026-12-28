package app.ajimi.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.lists.ThemeList
import app.ajimi.domain.lists.ThemeLists
import app.ajimi.ui.components.touchRow

/** Les listes où le resto est rangé, et de quoi en changer (AJI-100). */
@Composable
fun RestaurantThemeLists(
    all: List<ThemeList>,
    mine: Set<String>,
    onSet: (Set<String>) -> Unit,
    onCreate: (String, (String?) -> Unit) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        all.filter { it.id in mine }.forEach { list ->
            AssistChip(onClick = { picking = true }, label = { Text(list.name) })
        }
        AssistChip(
            onClick = { picking = true },
            label = { Text(stringResource(R.string.lists_on_restaurant)) },
            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.List, contentDescription = null) },
        )
    }
    if (picking) {
        ThemeListPicker(all, mine, onCreate, onDone = { chosen ->
            picking = false
            if (chosen != mine) onSet(chosen)
        }, onDismiss = { picking = false })
    }
}

@Composable
private fun ThemeListPicker(
    all: List<ThemeList>,
    mine: Set<String>,
    onCreate: (String, (String?) -> Unit) -> Unit,
    onDone: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf(mine.toList()) }
    var name by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lists_pick_title)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                all.forEach { list ->
                    Row(
                        Modifier.touchRow().toggleable(list.id in chosen, role = Role.Checkbox) { checked ->
                            chosen = if (checked) chosen + list.id else chosen - list.id
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = list.id in chosen, onCheckedChange = null)
                        Text(list.name, Modifier.weight(1f))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it.take(ThemeLists.MAX_LENGTH + 10)
                            invalid = false
                        },
                        label = { Text(stringResource(R.string.lists_new)) },
                        singleLine = true,
                        isError = invalid,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = name.isNotBlank(), onClick = {
                        onCreate(name) { id ->
                            if (id == null) {
                                invalid = true
                            } else {
                                if (id !in chosen) chosen = chosen + id
                                name = ""
                            }
                        }
                    }) { Text(stringResource(R.string.lists_create)) }
                }
                if (invalid) {
                    Text(
                        stringResource(R.string.lists_invalid),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(chosen.toSet()) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
