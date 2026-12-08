package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.restaurant.Tags

@Composable
fun RestaurantDetailScreen(
    onEdit: (String) -> Unit,
    onGone: () -> Unit,
    viewModel: RestaurantDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    when (val current = state) {
        RestaurantDetailState.Loading -> Unit
        RestaurantDetailState.Gone -> LaunchedEffect(Unit) { onGone() }
        is RestaurantDetailState.Loaded -> RestaurantDetail(
            current.restaurant,
            onEdit = { onEdit(current.restaurant.id) },
            onDelete = { confirmDelete = true },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.restaurant_delete_title)) },
            text = { Text(stringResource(R.string.restaurant_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(onGone)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun RestaurantDetail(restaurant: RestaurantEntity, onEdit: () -> Unit, onDelete: () -> Unit) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(restaurant.name, style = MaterialTheme.typography.headlineSmall)
        Field(R.string.restaurant_address, restaurant.address)
        Field(R.string.restaurant_district, restaurant.district)
        Field(R.string.restaurant_cuisine, restaurant.cuisine)
        Field(R.string.restaurant_price, restaurant.priceLevel?.let(::priceLabel).orEmpty())
        Field(R.string.restaurant_tags, Tags.format(restaurant.tags))
        Field(R.string.restaurant_recommended_by, restaurant.recommendedBy)
        Field(R.string.restaurant_note, restaurant.note)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onEdit, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.edit)) }
            OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.delete)) }
        }
    }
}

/** Un champ de la fiche, caché s'il est vide. */
@Composable
private fun Field(label: Int, value: String) {
    if (value.isEmpty()) return
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
