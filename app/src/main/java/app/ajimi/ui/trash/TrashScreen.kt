package app.ajimi.ui.trash

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.TrashItem
import app.ajimi.data.TrashRepository
import app.ajimi.domain.journal.EntityType
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.components.PhotoThumbnail
import app.ajimi.ui.restaurant.visitDay
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TrashViewModel @Inject constructor(private val trash: TrashRepository) : ViewModel() {
    val items: StateFlow<List<TrashItem>?> = trash.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun restore(item: TrashItem) {
        viewModelScope.launch { trash.restore(item.type, item.row.id) }
    }
}

/** Réglages → Corbeille (AJI-155) : ce qui a été supprimé depuis moins de 30 jours, par type. */
@Composable
fun TrashScreen(viewModel: TrashViewModel = hiltViewModel()) {
    val items = viewModel.items.collectAsStateWithLifecycle().value ?: return
    if (items.isEmpty()) {
        EmptyState(stringResource(R.string.trash_title), stringResource(R.string.trash_empty))
        return
    }
    LazyColumn {
        item(key = "help") {
            Text(
                stringResource(R.string.trash_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        items.groupBy { it.type }.forEach { (type, group) ->
            item(key = type.wire) {
                Text(
                    stringResource(headingOf(type)),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                )
            }
            items(group, key = { "${type.wire}:${it.row.id}" }) { item ->
                TrashLine(item, onRestore = { viewModel.restore(item) })
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun TrashLine(item: TrashItem, onRestore: () -> Unit) {
    val row = item.row
    // Une visite ou une photo n'a pas de nom : c'est son resto qui la dit.
    val title = row.name.ifBlank { row.restaurantName }.ifBlank { stringResource(R.string.trash_unnamed) }
    val day = row.epochDay?.let { visitDay(it, row.visitYear) }
    val place = row.restaurantName.takeIf { it.isNotBlank() && it != title }
    val left = pluralStringResource(R.plurals.trash_days_left, item.daysLeft, item.daysLeft)
    ListItem(
        leadingContent = row.sha256.takeIf { it.isNotEmpty() }?.let { sha -> { PhotoThumbnail(sha, size = 48.dp) } },
        supportingContent = {
            Text(listOfNotNull(listOfNotNull(place, day).joinToString(" · ").ifEmpty { null }, left).joinToString("\n"))
        },
        trailingContent = {
            val description = stringResource(R.string.trash_restore_item, title)
            TextButton(onClick = onRestore, modifier = Modifier.semantics { contentDescription = description }) {
                Text(stringResource(R.string.trash_restore))
            }
        },
    ) { Text(title) }
}

private fun headingOf(type: EntityType): Int = when (type) {
    EntityType.RESTAURANT -> R.string.trash_restaurants
    EntityType.VISIT -> R.string.trash_visits
    EntityType.DISH -> R.string.trash_dishes
    EntityType.PHOTO -> R.string.trash_photos
    EntityType.DISH_WISH -> R.string.trash_wishes
    EntityType.OUTING -> R.string.trash_outings
    EntityType.PERSON -> R.string.trash_people
    else -> R.string.trash_lists
}
