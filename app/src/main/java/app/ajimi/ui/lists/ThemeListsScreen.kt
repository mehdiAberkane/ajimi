package app.ajimi.ui.lists

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.UndoInbox
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.lists.ThemeList
import app.ajimi.domain.lists.ThemeLists
import app.ajimi.ui.booklet.rememberBookletExport
import app.ajimi.ui.components.EmptyState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ThemeListsViewModel @Inject constructor(private val repository: ThemeListRepository, private val undo: UndoInbox) : ViewModel() {
    val lists: StateFlow<List<ThemeList>?> = repository.observeLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** [onDone] reçoit faux si le nom est invalide ou déjà pris. */
    fun rename(id: String, name: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(repository.rename(id, name)) }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            undo.deleting(EntityType.THEME_LIST, id) { repository.delete(id) }
        }
    }
}

/** Réglages → Listes (AJI-100) : renommer ou supprimer une liste ; on en crée depuis une fiche. */
@Composable
fun ThemeListsScreen(viewModel: ThemeListsViewModel = hiltViewModel()) {
    val lists = viewModel.lists.collectAsStateWithLifecycle().value ?: return
    val booklet = rememberBookletExport()
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    if (lists.isEmpty()) {
        EmptyState(stringResource(R.string.lists_title), stringResource(R.string.lists_empty))
        return
    }
    LazyColumn {
        items(lists, key = { it.id }) { list ->
            ListItem(
                headlineContent = { Text(list.name) },
                supportingContent = { Text(pluralStringResource(R.plurals.lists_count, list.count, list.count)) },
                trailingContent = {
                    Row {
                        if (list.count > 0) {
                            TextButton(onClick = { booklet.ofList(list.id, list.name) }) { Text(stringResource(R.string.booklet_list)) }
                        }
                        IconButton(onClick = { renaming = list.id }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.lists_rename))
                        }
                        IconButton(onClick = { deleting = list.id }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                },
            )
            HorizontalDivider()
        }
    }
    lists.firstOrNull { it.id == renaming }?.let { list ->
        RenameDialog(list, onRename = { name, done -> viewModel.rename(list.id, name, done) }, onDismiss = { renaming = null })
    }
    lists.firstOrNull { it.id == deleting }?.let { list ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.lists_delete_title, list.name)) },
            text = { Text(stringResource(R.string.lists_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    viewModel.delete(list.id)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun RenameDialog(list: ThemeList, onRename: (String, (Boolean) -> Unit) -> Unit, onDismiss: () -> Unit) {
    // Le curseur au bout du nom, le clavier ouvert : on corrige sans avoir à viser.
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(list.name, TextRange(list.name.length)))
    }
    val name = field.text
    var refused by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lists_rename_title, list.name)) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = {
                    field = if (it.text.length > ThemeLists.MAX_LENGTH + 10) field else it
                    refused = false
                },
                singleLine = true,
                isError = refused,
                modifier = Modifier.focusRequester(focus),
                supportingText = if (refused) {
                    { Text(stringResource(R.string.lists_taken), color = MaterialTheme.colorScheme.error) }
                } else {
                    null
                },
            )
        },
        confirmButton = {
            TextButton(enabled = ThemeLists.clean(name) != null, onClick = {
                onRename(name) { ok -> if (ok) onDismiss() else refused = true }
            }) { Text(stringResource(R.string.lists_rename)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
