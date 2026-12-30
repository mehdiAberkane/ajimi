package app.ajimi.ui.memories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.PhotoRepository
import app.ajimi.data.ThemeListRepository
import app.ajimi.domain.photo.Memories
import app.ajimi.domain.photo.Memory
import app.ajimi.domain.photo.MemoryGroup
import app.ajimi.domain.photo.MemoryOrder
import app.ajimi.domain.visit.VisitDate
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.components.PhotoThumbnail
import app.ajimi.ui.restaurant.PhotoViewer
import app.ajimi.ui.restaurant.ViewedPhoto
import app.ajimi.ui.restaurant.visitDay
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class MemoriesState(val order: MemoryOrder, val photos: List<Memory>, val groups: List<MemoryGroup>)

@HiltViewModel
class MemoriesViewModel @Inject constructor(photos: PhotoRepository, lists: ThemeListRepository) : ViewModel() {
    private val order = MutableStateFlow(MemoryOrder.MONTH)

    val state: StateFlow<MemoriesState?> = combine(order, photos.observeMemories(), lists.observeMemberships()) { by, all, of ->
        MemoriesState(by, all, Memories.group(all, by, of.mapValues { (_, lists) -> lists.map { it.listId to it.name } }))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun sortBy(value: MemoryOrder) {
        order.value = value
    }
}

/** Réglages → Souvenirs (AJI-159) : toutes les photos du carnet, par mois, par resto ou par liste. */
@Composable
fun MemoriesScreen(onOpen: (restaurantId: String, visitId: String?) -> Unit, viewModel: MemoriesViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value ?: return
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    if (state.photos.isEmpty()) {
        EmptyState(stringResource(R.string.memories_title), stringResource(R.string.memories_empty))
        return
    }
    Column {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MemoryOrder.entries.forEach {
                FilterChip(selected = it == state.order, onClick = {
                    viewModel.sortBy(it)
                }, label = { Text(stringResource(orderLabel(it))) })
            }
        }
        // Seules les vignettes à l'écran sont lues : la grille reste légère, même avec des milliers de photos.
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.groups.forEach { group ->
                item(key = "group:${group.key}", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        groupTitle(group, state.order),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                    )
                }
                items(group.photos, key = { "${group.key}/${it.id}" }) { photo ->
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        PhotoThumbnail(photo.sha256, maxWidth, Modifier.clickable { viewing = photo.id })
                    }
                }
            }
        }
    }
    state.photos.firstOrNull { it.id == viewing }?.let { photo ->
        val visited = photo.visitId.isNotEmpty()
        PhotoViewer(
            Memories.together(state.photos, photo).map { ViewedPhoto(it.id, it.sha256) },
            first = photo.id,
            title = listOfNotNull(photo.restaurantName, if (visited) visitDay(photo.epochDay, photo.year) else null).joinToString(" · "),
            actionLabel = stringResource(if (visited) R.string.memories_open_visit else R.string.memories_open_place),
            onAction = {
                viewing = null
                onOpen(photo.restaurantId, photo.visitId.takeIf { visited })
            },
            onDismiss = { viewing = null },
        )
    }
}

private fun orderLabel(order: MemoryOrder): Int = when (order) {
    MemoryOrder.MONTH -> R.string.memories_by_month
    MemoryOrder.RESTAURANT -> R.string.memories_by_place
    MemoryOrder.LIST -> R.string.memories_by_list
}

@Composable
private fun groupTitle(group: MemoryGroup, order: MemoryOrder): String = when (order) {
    MemoryOrder.MONTH -> group.month?.let(::monthTitle) ?: visitDay(VisitDate.UNKNOWN, group.year)
    MemoryOrder.RESTAURANT -> group.name.orEmpty()
    MemoryOrder.LIST -> group.name ?: stringResource(R.string.memories_no_list)
}

private fun monthTitle(month: YearMonth): String {
    val locale = AppLanguage.locale
    return month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).replaceFirstChar { it.titlecase(locale) }
}
