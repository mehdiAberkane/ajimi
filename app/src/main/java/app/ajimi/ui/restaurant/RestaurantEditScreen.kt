package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.restaurant.RestaurantError
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.SharedLink

@Composable
fun RestaurantEditScreen(
    onSaved: (String) -> Unit,
    viewModel: RestaurantEditViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) return
    val draft = state.draft

    Column(
        Modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextInput(
            value = draft.name,
            onChange = { v -> viewModel.edit { it.copy(name = v) } },
            label = R.string.restaurant_name,
            max = RestaurantForm.NAME_MAX,
            error = when {
                RestaurantError.NAME_REQUIRED in state.errors -> R.string.restaurant_name_required
                else -> null
            },
        )
        TextInput(draft.address, { v -> viewModel.edit { it.copy(address = v) } }, R.string.restaurant_address, RestaurantForm.ADDRESS_MAX)
        TextInput(draft.district, { v -> viewModel.edit { it.copy(district = v) } }, R.string.restaurant_district, RestaurantForm.SHORT_MAX)
        TextInput(draft.cuisine, { v -> viewModel.edit { it.copy(cuisine = v) } }, R.string.restaurant_cuisine, RestaurantForm.SHORT_MAX)

        Text(stringResource(R.string.restaurant_price), style = MaterialTheme.typography.labelLarge)
        val levels = listOf(null, 1, 2, 3, 4)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            levels.forEachIndexed { index, level ->
                SegmentedButton(
                    selected = draft.priceLevel == level,
                    onClick = { viewModel.edit { it.copy(priceLevel = level) } },
                    shape = SegmentedButtonDefaults.itemShape(index, levels.size),
                    icon = {},
                ) { Text(level?.let(::priceLabel) ?: "?") }
            }
        }

        TextInput(
            draft.tags, { v -> viewModel.edit { it.copy(tags = v) } }, R.string.restaurant_tags, 400,
            help = R.string.restaurant_tags_help,
        )
        TextInput(draft.recommendedBy, { v -> viewModel.edit { it.copy(recommendedBy = v) } }, R.string.restaurant_recommended_by, RestaurantForm.SHORT_MAX)
        TextInput(
            draft.note, { v -> viewModel.edit { it.copy(note = v) } }, R.string.restaurant_note, RestaurantForm.NOTE_MAX,
            singleLine = false,
        )

        TextInput(
            draft.sourceUrl, { v -> viewModel.edit { it.copy(sourceUrl = v.trim()) } }, R.string.restaurant_link, SharedLink.URL_MAX,
            error = if (RestaurantError.INVALID_LINK in state.errors) R.string.restaurant_link_error else null,
        )
        if (draft.latitude != null && draft.longitude != null) {
            Text(
                stringResource(R.string.restaurant_position_known),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (RestaurantError.TOO_LONG in state.errors) {
            Text(stringResource(R.string.restaurant_too_long), color = MaterialTheme.colorScheme.error)
        }

        Button(onClick = { viewModel.save(onSaved) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.save))
        }
    }
}

@Composable
private fun TextInput(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    max: Int,
    error: Int? = null,
    help: Int? = null,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        // On laisse dépasser un peu pour que le collage ne soit pas tronqué en silence ; la validation tranche.
        onValueChange = { onChange(it.take(max + 20)) },
        label = { Text(stringResource(label)) },
        isError = error != null,
        supportingText = (error ?: help)?.let { { Text(stringResource(it)) } },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}
