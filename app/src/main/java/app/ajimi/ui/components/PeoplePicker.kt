package app.ajimi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.person.PersonName

/**
 * « Avec qui » : les personnes choisies en puces, un champ qui propose celles du carnet,
 * et « Ajouter X » quand le nom est nouveau.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeoplePicker(
    selected: List<String>,
    query: String,
    known: List<String>,
    onQuery: (String) -> Unit,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedKeys = selected.map(PersonName::key).toSet()
    val suggestions = PersonName.suggest(known.filter { PersonName.key(it) !in selectedKeys }, query, { it })
    val clean = PersonName.clean(query)
    val isNew = clean != null && known.none { PersonName.key(it) == PersonName.key(clean) } && PersonName.key(clean) !in selectedKeys

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.visit_people), style = MaterialTheme.typography.labelLarge)
        if (selected.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                selected.forEach { name ->
                    InputChip(
                        selected = true,
                        onClick = { onRemove(name) },
                        label = { Text(name) },
                        trailingIcon = {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.remove_person, name),
                                Modifier.size(InputChipDefaults.IconSize),
                            )
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { onQuery(it.take(PersonName.MAX_LENGTH + 10)) },
            label = { Text(stringResource(R.string.visit_people_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                (suggestions.firstOrNull() ?: clean?.takeIf { isNew })?.let(onAdd)
            }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (suggestions.isNotEmpty() || isNew) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                suggestions.forEach { name -> SuggestionChip(onClick = { onAdd(name) }, label = { Text(name) }) }
                if (isNew) SuggestionChip(onClick = { onAdd(clean) }, label = { Text(stringResource(R.string.add_person, clean)) })
            }
        }
    }
}

