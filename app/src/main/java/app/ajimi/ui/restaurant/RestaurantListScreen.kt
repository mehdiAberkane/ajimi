package app.ajimi.ui.restaurant

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.search.SearchExcerpt
import app.ajimi.domain.search.SearchField
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.cuisine.CuisineDialog

/**
 * La liste « À tester » ([tried] faux) ou « Testés » ([tried] vrai).
 * Un appui long coche un resto : on peut alors en cocher d'autres et leur donner un type de cuisine d'un coup (AJI-69).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestaurantListScreen(tried: Boolean, onOpen: (String) -> Unit, viewModel: RestaurantListViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state ?: return
    val items = if (tried) current.lists.tried else current.lists.toTry
    val filtering = tried && current.withPerson != null

    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    // Retour ferme le clavier, puis la recherche, puis l'appli.
    BackHandler(enabled = query.isNotEmpty() && !WindowInsets.isImeVisible) { viewModel.search("") }

    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val cuisines by viewModel.cuisines.collectAsStateWithLifecycle()
    // Déclaré après celui de la recherche : retour quitte d'abord la sélection.
    BackHandler(enabled = selection.active) { viewModel.clearSelection() }
    AssignedToast(viewModel)
    var choosing by rememberSaveable { mutableStateOf(false) }
    var replacing by rememberSaveable { mutableStateOf<Pair<String, Int>?>(null) }
    val rows = RowActions(
        selection = selection.ids.takeIf { selection.active },
        onOpen = onOpen,
        onToggle = viewModel::toggle,
    )
    val shown = if (query.isNotBlank()) results?.items.orEmpty().map { it.summary.restaurant.id } else items.map { it.restaurant.id }

    Column {
        if (selection.active) {
            SelectionBar(selection, onAll = {
                viewModel.selectAll(shown)
            }, onCuisine = { choosing = true }, onCancel = viewModel::clearSelection)
        } else if (current.hasRestaurants || query.isNotEmpty()) {
            SearchField(query, viewModel::search)
        }
        if (query.isNotBlank()) {
            results?.let { SearchResultList(it, rows) }
            return@Column
        }
        if (current.hasRestaurants) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tried && current.people.isNotEmpty()) PersonFilter(current.people, current.withPerson, viewModel::filterWith)
                FilterChip(
                    selected = current.withoutCuisine,
                    onClick = { viewModel.filterWithoutCuisine(!current.withoutCuisine) },
                    label = { Text(stringResource(R.string.filter_without_cuisine)) },
                )
            }
        }
        when {
            items.isNotEmpty() -> RestaurantList(items, tried, rows)
            current.withoutCuisine -> EmptyState(stringResource(R.string.filter_without_cuisine_empty), "")
            filtering -> EmptyState(stringResource(R.string.filter_empty), "")
            else -> EmptyLists(tried)
        }
    }

    if (choosing) {
        // Plusieurs restos, plusieurs types : rien n'est coché d'avance.
        CuisineDialog(
            selected = null,
            cuisines = cuisines,
            onChoose = { name ->
                choosing = false
                val count = viewModel.replaced(name)
                if (count == 0) viewModel.assign(name, keepExisting = false) else replacing = name to count
            },
            onDismiss = { choosing = false },
        )
    }
    replacing?.let { (name, count) ->
        ReplaceDialog(
            name = name,
            count = count,
            onReplace = {
                replacing = null
                viewModel.assign(name, keepExisting = false)
            },
            onKeep = {
                replacing = null
                viewModel.assign(name, keepExisting = true)
            },
            onDismiss = { replacing = null },
        )
    }
}

/** Ce qu'un appui sur un resto fait : l'ouvrir, ou le cocher pendant une sélection ([selection] non nul). */
private class RowActions(val selection: Set<String>?, val onOpen: (String) -> Unit, val onToggle: (String) -> Unit)

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.restaurantClicks(id: String, actions: RowActions): Modifier = combinedClickable(
    onClick = { if (actions.selection != null) actions.onToggle(id) else actions.onOpen(id) },
    onLongClick = { actions.onToggle(id) },
)

@Composable
private fun SelectionBar(selection: Selection, onAll: () -> Unit, onCuisine: () -> Unit, onCancel: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel, enabled = !selection.busy) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.selection_cancel))
            }
            Text(
                pluralStringResource(R.plurals.selection_count, selection.ids.size, selection.ids.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAll, enabled = !selection.busy) { Text(stringResource(R.string.selection_all)) }
            TextButton(onClick = onCuisine, enabled = !selection.busy) { Text(stringResource(R.string.restaurant_cuisine)) }
        }
        if (selection.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun ReplaceDialog(name: String, count: Int, onReplace: () -> Unit, onKeep: () -> Unit, onDismiss: () -> Unit) {
    val shown = name.ifEmpty { stringResource(R.string.cuisine_none) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.selection_replace_title, shown)) },
        text = { Text(pluralStringResource(R.plurals.selection_replace_body, count, count)) },
        // L'un sous l'autre : « Seulement ceux sans type » est trop long pour tenir sur une ligne avec les autres.
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onKeep) { Text(stringResource(R.string.selection_keep)) }
                TextButton(onClick = onReplace) { Text(stringResource(R.string.selection_replace)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** « 12 restos modifiés », une fois. */
@Composable
private fun AssignedToast(viewModel: RestaurantListViewModel) {
    val count = viewModel.assigned.collectAsStateWithLifecycle().value ?: return
    val context = LocalContext.current
    val text = pluralStringResource(R.plurals.selection_done, count, count)
    LaunchedEffect(count) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        viewModel.assigned.value = null
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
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

@Composable
private fun SearchResultList(results: SearchResults, rows: RowActions) {
    if (results.items.isEmpty()) {
        EmptyState(stringResource(R.string.search_none), stringResource(R.string.search_none_body))
        return
    }
    // Une nouvelle recherche repart du haut ; au retour d'une fiche, on retrouve sa place.
    key(results.query) {
        LazyColumn(Modifier.imePadding(), contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Text(
                    pluralStringResource(R.plurals.search_count, results.items.size, results.items.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            items(results.items, key = { it.summary.restaurant.id }) { (summary, excerpt) ->
                val id = summary.restaurant.id
                RestaurantRow(
                    summary,
                    tried = summary.visitCount > 0,
                    Modifier.restaurantClicks(id, rows),
                    rows.selection?.contains(id),
                    excerpt,
                )
                HorizontalDivider()
            }
        }
    }
}

@StringRes
private fun fieldLabel(field: SearchField): Int = when (field) {
    SearchField.NAME -> R.string.restaurant_name
    SearchField.CUISINE -> R.string.restaurant_cuisine
    SearchField.DISTRICT -> R.string.restaurant_district
    SearchField.DISH -> R.string.search_in_dish
    SearchField.DISH_COMMENT -> R.string.search_in_dish_comment
    SearchField.VISIT_COMMENT -> R.string.search_in_comment
    SearchField.NOTE -> R.string.restaurant_note
    SearchField.RECOMMENDED_BY -> R.string.restaurant_recommended_by
    SearchField.TAGS -> R.string.restaurant_tags
    SearchField.ADDRESS -> R.string.restaurant_address
}

@Composable
private fun EmptyLists(tried: Boolean) {
    if (tried) {
        EmptyState(stringResource(R.string.tried_empty_title), stringResource(R.string.tried_empty_body))
    } else {
        EmptyState(stringResource(R.string.to_try_empty_title), stringResource(R.string.to_try_empty_body))
    }
}

@Composable
private fun RestaurantList(items: List<RestaurantSummary>, tried: Boolean, rows: RowActions) {
    // Place en bas pour que le bouton « + » ne cache pas le dernier resto.
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        items(items, key = { it.restaurant.id }) { summary ->
            val id = summary.restaurant.id
            RestaurantRow(summary, tried, Modifier.restaurantClicks(id, rows), rows.selection?.contains(id))
            HorizontalDivider()
        }
    }
}

/** Filtre « restos où on est allés avec X ». */
@Composable
private fun PersonFilter(people: List<PersonSummary>, selected: PersonSummary?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null,
            onClick = { open = true },
            label = { Text(selected?.let { stringResource(R.string.filter_with, it.name) } ?: stringResource(R.string.filter_anyone)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.filter_clear)) }, onClick = {
                open = false
                onSelect(null)
            })
            people.forEach { person ->
                DropdownMenuItem(text = { Text(person.name) }, onClick = {
                    open = false
                    onSelect(person.id)
                })
            }
        }
    }
}

@Composable
private fun RestaurantRow(
    summary: RestaurantSummary,
    tried: Boolean,
    modifier: Modifier,
    selected: Boolean?,
    excerpt: SearchExcerpt? = null,
) {
    val r = summary.restaurant
    ListItem(
        headlineContent = { Text(r.name) },
        // La case n'a pas d'action propre : toute la ligne coche, et la lit pour un lecteur d'écran.
        leadingContent = selected?.let { checked -> { Checkbox(checked = checked, onCheckedChange = null) } },
        supportingContent = {
            val details = listOfNotNull(
                r.cuisine.takeIf { it.isNotEmpty() },
                r.district.takeIf { it.isNotEmpty() },
                r.priceLevel?.let(::priceLabel),
            ).joinToString(" · ")
            val visits = if (tried) pluralStringResource(R.plurals.visit_count, summary.visitCount, summary.visitCount) else null
            val line = listOfNotNull(details.takeIf { it.isNotEmpty() }, visits).joinToString(" — ")
            val status = placeStatusLabel(r.status)
            if (line.isNotEmpty() || status != null || excerpt != null) {
                Column {
                    if (line.isNotEmpty()) Text(line)
                    excerpt?.let {
                        Text(
                            stringResource(R.string.search_excerpt, stringResource(fieldLabel(it.field)), it.text),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    status?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        trailingContent = {
            if (tried) {
                Text(
                    summary.averageScore?.let { stringResource(R.string.average_out_of_ten, Ranking.format(it)) } ?: "–",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        modifier = modifier,
    )
}

/** « En travaux », « Fermé définitivement » ; rien si c'est ouvert. */
@StringRes
internal fun placeStatusLabel(status: PlaceStatus): Int? = when (status) {
    PlaceStatus.OPEN -> null
    PlaceStatus.WORKS -> R.string.place_status_works
    PlaceStatus.CLOSED -> R.string.place_status_closed
}

/** 1 → « € », 4 → « €€€€ ». */
fun priceLabel(level: Int): String = "€".repeat(level.coerceIn(1, 4))
