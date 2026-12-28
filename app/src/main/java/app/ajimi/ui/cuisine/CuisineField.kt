package app.ajimi.ui.cuisine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.cuisine.Cuisines

/** Le type de cuisine d'un resto : il se choisit dans la liste, il ne se tape pas. */
@Composable
fun CuisineField(
    value: String,
    cuisines: List<Cuisine>,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    invalid: Boolean = false,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { if (it is PressInteraction.Release) choosing = true }
    }
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        isError = invalid,
        supportingText = if (invalid) ({ Text(stringResource(R.string.field_too_long, Cuisines.MAX_LENGTH)) }) else null,
        singleLine = true,
        label = { Text(stringResource(R.string.restaurant_cuisine)) },
        // Un vrai bouton : un lecteur d'écran ne peut pas ouvrir la liste en touchant le champ.
        trailingIcon = {
            IconButton(onClick = { choosing = true }) {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = stringResource(R.string.cuisine_choose))
            }
        },
        interactionSource = interactions,
        modifier = modifier.fillMaxWidth(),
    )
    if (choosing) {
        CuisineDialog(
            selected = value,
            cuisines = cuisines,
            onChoose = {
                choosing = false
                onChange(it)
            },
            onDismiss = { choosing = false },
        )
    }
}

/** La liste, avec recherche, et « Ajouter X » quand le nom cherché n'y est pas. Rien n'est coché si [selected] est nul. */
@Composable
internal fun CuisineDialog(selected: String?, cuisines: List<Cuisine>, onChoose: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = Cuisines.search(cuisines, query)
    val new = Cuisines.clean(query)?.takeIf { name -> cuisines.none { Cuisines.key(it.name) == Cuisines.key(name) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.restaurant_cuisine)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(Cuisines.MAX_LENGTH + 10) },
                    label = { Text(stringResource(R.string.cuisine_search)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    // « Terminé » ne choisit que s'il n'y a pas de doute : un seul résultat, ou un nom nouveau.
                    keyboardActions = KeyboardActions(onDone = {
                        val exact = found.firstOrNull { Cuisines.key(it.name) == Cuisines.key(query) }
                        (exact ?: found.singleOrNull())?.let { onChoose(it.name) } ?: new?.takeIf { found.isEmpty() }?.let(onChoose)
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (new != null) {
                        item(key = "new") {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.cuisine_add, new)) },
                                leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                                colors = onDialog(),
                                modifier = Modifier.clickable { onChoose(new) },
                            )
                        }
                    }
                    cuisineChoices(found, selected, withNone = query.isBlank(), onChoose)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Les types à choisir, celui de [selected] coché (aucun s'il est nul), et « Aucun type » en tête si [withNone]. */
internal fun androidx.compose.foundation.lazy.LazyListScope.cuisineChoices(
    cuisines: List<Cuisine>,
    selected: String?,
    withNone: Boolean,
    onChoose: (String) -> Unit,
) {
    if (withNone) item(key = "none") { Choice(stringResource(R.string.cuisine_none), selected?.isEmpty() == true) { onChoose("") } }
    items(cuisines, key = { "c:" + Cuisines.key(it.name) }) { cuisine ->
        Choice(cuisine.name, selected != null && Cuisines.key(cuisine.name) == Cuisines.key(selected)) { onChoose(cuisine.name) }
    }
}

@Composable
private fun Choice(name: String, checked: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(name) },
        trailingContent = if (checked) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
        colors = onDialog(),
        modifier = Modifier.selectable(checked, role = Role.RadioButton, onClick = onClick),
    )
}

/** Dans une fenêtre, les lignes gardent le fond de la fenêtre. */
@Composable
private fun onDialog() = ListItemDefaults.colors(containerColor = Color.Transparent)
