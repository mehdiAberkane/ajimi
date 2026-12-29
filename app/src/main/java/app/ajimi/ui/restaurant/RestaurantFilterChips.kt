package app.ajimi.ui.restaurant

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.domain.restaurant.FilterValue
import app.ajimi.ui.components.SpokenText
import app.ajimi.ui.components.announcedAsCheckbox
import app.ajimi.ui.components.spokenPrice

// La recherche et les filtres par champ, partagés par les listes (AJI-68) et la carte (AJI-108).

/** Un champ : ses valeurs à cocher ; le menu reste ouvert pour en cocher plusieurs. */
@Composable
internal fun FieldFilter(
    field: FilterField,
    values: List<FilterValue>,
    keys: Set<String>,
    onToggle: (FilterField, String) -> Unit,
    onClear: (FilterField) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val name = stringResource(fieldName(field))
    val chosen = values.filter { it.key in keys }
    val label = when {
        chosen.isEmpty() -> name
        chosen.size == 1 -> valueLabel(field, chosen.single())
        else -> stringResource(R.string.filter_many, name, chosen.size)
    }
    val spoken = if (chosen.size == 1) valueSpoken(field, chosen.single()) else label
    Box {
        FilterChip(
            selected = keys.isNotEmpty(),
            onClick = { open = true },
            label = { SpokenText(label, spoken) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 400.dp)) {
            if (keys.isNotEmpty()) {
                DropdownMenuItem(text = { Text(stringResource(R.string.filter_clear_field)) }, onClick = {
                    open = false
                    onClear(field)
                })
            }
            values.forEach { value ->
                DropdownMenuItem(
                    text = {
                        SpokenText(
                            stringResource(R.string.filter_value_count, valueLabel(field, value), value.count),
                            stringResource(R.string.filter_value_count, valueSpoken(field, value), value.count),
                        )
                    },
                    leadingIcon = { Checkbox(checked = value.key in keys, onCheckedChange = null) },
                    onClick = { onToggle(field, value.key) },
                    modifier = Modifier.announcedAsCheckbox(value.key in keys),
                )
            }
        }
    }
}

@StringRes
internal fun fieldName(field: FilterField): Int = when (field) {
    FilterField.LIST -> R.string.filter_list
    FilterField.CUISINE -> R.string.restaurant_cuisine
    FilterField.DISTRICT -> R.string.restaurant_district
    FilterField.PRICE -> R.string.restaurant_price
    FilterField.TAG -> R.string.restaurant_tags
    FilterField.RECOMMENDED_BY -> R.string.restaurant_recommended_by
}

@Composable
internal fun valueLabel(field: FilterField, value: FilterValue): String = when {
    value.key.isEmpty() && field == FilterField.CUISINE -> stringResource(R.string.filter_without_cuisine)
    value.key.isEmpty() && field == FilterField.LIST -> stringResource(R.string.filter_no_list)
    value.key.isEmpty() -> stringResource(R.string.filter_unset)
    field == FilterField.PRICE -> priceLabel(value.key.toInt())
    else -> value.label
}

@Composable
private fun valueSpoken(field: FilterField, value: FilterValue): String =
    if (field == FilterField.PRICE && value.key.isNotEmpty()) spokenPrice(value.key.toInt()) else valueLabel(field, value)

/** « 12 restos sur 340 » et de quoi tout effacer. */
@Composable
internal fun FilterSummary(shown: Int, total: Int, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            pluralStringResource(R.plurals.filter_count, shown, shown, total),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onClear) { Text(stringResource(R.string.filter_clear_all)) }
    }
}

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.search_clear))
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
