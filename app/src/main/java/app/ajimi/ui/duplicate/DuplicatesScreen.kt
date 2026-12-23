package app.ajimi.ui.duplicate

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.DuplicateCards
import app.ajimi.data.DuplicateList
import app.ajimi.data.DuplicateRepository
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.DuplicatePair
import app.ajimi.domain.restaurant.DuplicateReason
import app.ajimi.ui.components.EmptyState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DuplicatesViewModel @Inject constructor(private val repository: DuplicateRepository) : ViewModel() {
    val state: StateFlow<DuplicateList?> = repository.observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun wouldCutNote(kept: RestaurantSummary, other: RestaurantSummary) = repository.wouldCutNote(kept.restaurant, other.restaurant)

    /** [onDone] reçoit faux si l'une des fiches a disparu entre-temps. */
    fun merge(keptId: String, otherId: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(repository.merge(keptId, otherId)) }
    }

    fun dismiss(pair: DuplicatePair) {
        viewModelScope.launch { repository.dismiss(pair) }
    }

    fun forgetDismissed() {
        viewModelScope.launch { repository.forgetDismissed() }
    }
}

/** Réglages → Fiches en double (AJI-57) : chaque paire est proposée, rien n'est fusionné sans confirmation. */
@Composable
fun DuplicatesScreen(onOpen: (String) -> Unit, viewModel: DuplicatesViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value ?: return
    var merging by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val failed = stringResource(R.string.duplicates_failed)

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.pairs.isEmpty()) {
            item { EmptyState(stringResource(R.string.duplicates_title), stringResource(R.string.duplicates_none)) }
        } else {
            item { Text(pluralStringResource(R.plurals.duplicates_count, state.pairs.size, state.pairs.size)) }
        }
        items(state.pairs, key = { it.pair.key }) { cards ->
            PairCard(cards, onOpen, onMerge = { merging = cards.pair.key }, onDistinct = { viewModel.dismiss(cards.pair) })
        }
        if (state.dismissed > 0) {
            item {
                TextButton(onClick = viewModel::forgetDismissed) {
                    Text(pluralStringResource(R.plurals.duplicates_again, state.dismissed, state.dismissed))
                }
            }
        }
    }
    state.pairs.firstOrNull { it.pair.key == merging }?.let { cards ->
        MergeDialog(
            cards = cards,
            wouldCutNote = viewModel::wouldCutNote,
            onMerge = { kept, other ->
                merging = null
                viewModel.merge(kept.restaurant.id, other.restaurant.id) { ok ->
                    if (!ok) Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { merging = null },
        )
    }
}

@StringRes
private fun label(reason: DuplicateReason): Int = when (reason) {
    DuplicateReason.SAME_PLACE -> R.string.duplicates_same_place
    DuplicateReason.SAME_NAME_NEARBY -> R.string.duplicates_same_name_nearby
    DuplicateReason.CLOSE_NAME_NEARBY -> R.string.duplicates_close_name_nearby
    DuplicateReason.SAME_NAME -> R.string.duplicates_same_name
}

@Composable
private fun PairCard(cards: DuplicateCards, onOpen: (String) -> Unit, onMerge: () -> Unit, onDistinct: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(label(cards.reason)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            listOf(cards.suggested, cards.other).forEach { summary ->
                RestaurantLines(summary, Modifier.fillMaxWidth().clickable { onOpen(summary.restaurant.id) }.padding(vertical = 4.dp))
                HorizontalDivider()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onMerge) { Text(stringResource(R.string.duplicates_merge)) }
                OutlinedButton(onClick = onDistinct) { Text(stringResource(R.string.duplicates_distinct)) }
            }
        }
    }
}

/** Le nom, et ce qui aide à distinguer deux fiches du même nom. */
@Composable
private fun RestaurantLines(summary: RestaurantSummary, modifier: Modifier = Modifier) {
    val visits = if (summary.visitCount == 0) {
        stringResource(R.string.duplicates_never_visited)
    } else {
        pluralStringResource(R.plurals.visit_count, summary.visitCount, summary.visitCount)
    }
    val place = with(summary.restaurant) { address.ifEmpty { district } }
    Column(modifier) {
        Text(summary.restaurant.name, style = MaterialTheme.typography.titleMedium)
        Text(
            listOf(place, summary.restaurant.cuisine, visits).filter { it.isNotEmpty() }.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MergeDialog(
    cards: DuplicateCards,
    wouldCutNote: (RestaurantSummary, RestaurantSummary) -> Boolean,
    onMerge: (RestaurantSummary, RestaurantSummary) -> Unit,
    onDismiss: () -> Unit,
) {
    var keepSuggested by rememberSaveable(cards.pair.key) { mutableStateOf(true) }
    val (kept, other) = if (keepSuggested) cards.suggested to cards.other else cards.other to cards.suggested
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.duplicates_merge_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to cards.suggested, false to cards.other).forEach { (suggested, summary) ->
                    val selected = keepSuggested == suggested
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { keepSuggested = suggested },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(12.dp))
                        RestaurantLines(summary)
                    }
                }
                Text(stringResource(R.string.duplicates_merge_body))
                if (wouldCutNote(kept, other)) {
                    Text(stringResource(R.string.duplicates_note_cut), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onMerge(kept, other) }) { Text(stringResource(R.string.duplicates_merge_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
