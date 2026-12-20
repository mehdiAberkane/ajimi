package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.data.local.DishWishEntity
import app.ajimi.domain.dish.DishForm

/** « À goûter la prochaine fois » sur la fiche (AJI-98) : les envies partagées, et de quoi en ajouter. */
@Composable
internal fun DishWishesSection(wishes: List<DishWishEntity>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var draft by rememberSaveable { mutableStateOf("") }
    val add = {
        if (draft.isNotBlank()) onAdd(draft)
        draft = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.wish_title), style = MaterialTheme.typography.titleMedium)
        if (wishes.isEmpty()) {
            Text(
                stringResource(R.string.wish_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            wishes.forEach { wish ->
                InputChip(
                    selected = false,
                    onClick = { onRemove(wish.id) },
                    label = { Text(wish.name) },
                    trailingIcon = {
                        Icon(Icons.Filled.Close, stringResource(R.string.wish_remove, wish.name), Modifier.size(18.dp))
                    },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(DishForm.NAME_MAX) },
                label = { Text(stringResource(R.string.wish_add_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = add, enabled = draft.isNotBlank()) { Text(stringResource(R.string.wish_add)) }
        }
    }
}

/** En tête d'une nouvelle visite (AJI-98) : ce qu'on s'était promis de goûter ici. */
@Composable
internal fun DishWishReminder(wishes: List<DishWishEntity>) {
    if (wishes.isEmpty()) return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.wish_reminder), style = MaterialTheme.typography.titleSmall)
            Text(wishes.joinToString(" · ") { it.name })
        }
    }
}

/** En ajoutant un plat (AJI-98) : une envie en un geste ; une fois noté, le plat n'est plus une envie. */
@Composable
internal fun DishWishSuggestions(wishes: List<DishWishEntity>, onPick: (String) -> Unit) {
    if (wishes.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.wish_reminder), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            wishes.forEach { wish -> SuggestionChip(onClick = { onPick(wish.name) }, label = { Text(wish.name) }) }
        }
    }
}
