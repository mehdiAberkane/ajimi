package app.ajimi.ui.person

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.person.PersonName
import app.ajimi.ui.components.DietChips
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.components.dietNames
import app.ajimi.ui.restaurant.ConfirmDialog
import app.ajimi.ui.restaurant.visitDay

/** Le carnet de personnes : des prénoms propres au carnet, jamais les contacts du téléphone. */
@Composable
fun PeopleScreen(onOpen: (String) -> Unit, viewModel: PeopleViewModel = hiltViewModel()) {
    val people by viewModel.people.collectAsStateWithLifecycle()
    val list = people ?: return
    if (list.isEmpty()) {
        EmptyState(stringResource(R.string.people_empty_title), stringResource(R.string.people_empty_body))
        return
    }
    LazyColumn {
        items(list, key = { it.id }) { person ->
            ListItem(
                headlineContent = { Text(person.name) },
                supportingContent = {
                    val visits = pluralStringResource(R.plurals.visit_count, person.visitCount, person.visitCount)
                    Text(listOf(visits, dietNames(person.diets)).filter { it.isNotEmpty() }.joinToString(" · "))
                },
                modifier = Modifier.clickable { onOpen(person.id) },
            )
            HorizontalDivider()
        }
    }
}

/** Une personne : les visites faites avec elle, c'est-à-dire les restos où on est allés avec elle. */
@Composable
fun PersonScreen(onOpenRestaurant: (String) -> Unit, onGone: () -> Unit, viewModel: PersonViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    when (val current = state) {
        PersonState.Loading -> Unit
        PersonState.Gone -> LaunchedEffect(Unit) { onGone() }
        is PersonState.Loaded -> LazyColumn {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(current.person.name, style = MaterialTheme.typography.headlineSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { renaming = true }) { Text(stringResource(R.string.rename)) }
                        OutlinedButton(onClick = { deleting = true }) { Text(stringResource(R.string.delete)) }
                    }
                    DietChips(R.string.person_diets, R.string.person_diets_help, current.person.diets, viewModel::toggleDiet)
                    Text(stringResource(R.string.person_visits), style = MaterialTheme.typography.titleMedium)
                    if (current.visits.isEmpty()) {
                        Text(stringResource(R.string.person_no_visit), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            items(current.visits, key = { it.visitId }) { visit ->
                ListItem(
                    headlineContent = { Text(visit.restaurantName) },
                    supportingContent = { Text(visitDay(visit.dateEpochDay, visit.visitYear)) },
                    modifier = Modifier.clickable { onOpenRestaurant(visit.restaurantId) },
                )
                HorizontalDivider()
            }
        }
    }

    val loaded = state as? PersonState.Loaded
    if (renaming && loaded != null) {
        RenameDialog(
            initial = loaded.person.name,
            onSave = { name -> viewModel.rename(name) { ok -> if (ok) renaming = false } },
            onDismiss = { renaming = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = R.string.person_delete_title,
            body = R.string.person_delete_body,
            onConfirm = {
                deleting = false
                viewModel.delete()
            },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun RenameDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(PersonName.MAX_LENGTH + 10) },
                isError = PersonName.clean(name) == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = PersonName.clean(name) != null) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
