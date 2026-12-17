package app.ajimi.ui.cuisine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.cuisine.Cuisines

/** Réglages → Types de cuisine : chercher, ajouter, renommer (toucher un type), supprimer. */
@Composable
fun CuisinesScreen(viewModel: CuisinesViewModel = hiltViewModel()) {
    val cuisines by viewModel.cuisines.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val new = Cuisines.clean(query)?.takeIf { name -> cuisines.none { Cuisines.key(it.name) == Cuisines.key(name) } }

    Column(Modifier.imePadding()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(Cuisines.MAX_LENGTH + 10) },
            label = { Text(stringResource(R.string.cuisine_search)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn {
            if (new != null) {
                item(key = "new") {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.cuisine_add, new)) },
                        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                        modifier = Modifier.clickable {
                            viewModel.add(new)
                            query = ""
                        },
                    )
                }
            }
            items(Cuisines.search(cuisines, query), key = { "c:" + Cuisines.key(it.name) }) { cuisine ->
                ListItem(
                    headlineContent = { Text(cuisine.name) },
                    supportingContent = cuisine.restaurants.takeIf { it > 0 }?.let { count ->
                        { Text(pluralStringResource(R.plurals.cuisine_count, count, count)) }
                    },
                    trailingContent = {
                        IconButton(onClick = { deleting = cuisine.name }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.cuisine_delete, cuisine.name))
                        }
                    },
                    modifier = Modifier.clickable { renaming = cuisine.name },
                )
                HorizontalDivider()
            }
        }
    }

    renaming?.let { name ->
        RenameDialog(
            initial = name,
            cuisines = cuisines,
            onSave = { to ->
                renaming = null
                viewModel.rename(name, to)
            },
            onDismiss = { renaming = null },
        )
    }
    cuisines.firstOrNull { it.name == deleting }?.let { cuisine ->
        DeleteDialog(
            cuisine = cuisine,
            others = cuisines - cuisine,
            onDelete = { replacement ->
                deleting = null
                viewModel.remove(cuisine.name, replacement)
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun RenameDialog(initial: String, cuisines: List<Cuisine>, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val clean = Cuisines.clean(name)
    val merged = cuisines.firstOrNull { it.name != initial && Cuisines.key(it.name) == Cuisines.key(name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(Cuisines.MAX_LENGTH + 10) },
                isError = clean == null,
                supportingText = merged?.let { { Text(stringResource(R.string.cuisine_rename_merge, it.name)) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = {
            TextButton(onClick = { clean?.let(onSave) }, enabled = clean != null && clean != initial) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Un type utilisé demande par quoi le remplacer ; « Aucun type » est coché au départ. */
@Composable
private fun DeleteDialog(cuisine: Cuisine, others: List<Cuisine>, onDelete: (String) -> Unit, onDismiss: () -> Unit) {
    var replacement by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cuisine_delete_title, cuisine.name)) },
        text = {
            if (cuisine.restaurants == 0) {
                Text(stringResource(R.string.cuisine_delete_unused))
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pluralStringResource(R.plurals.cuisine_delete_used, cuisine.restaurants, cuisine.restaurants))
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        cuisineChoices(others, replacement, withNone = true) { replacement = it }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDelete(replacement) }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
