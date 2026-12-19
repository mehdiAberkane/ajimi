package app.ajimi.ui.restaurant

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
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
    val tab = current.tab(tried)
    val items = tab.items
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
        val searching = query.isNotBlank()
        if (current.hasRestaurants) {
            FilterBar(
                tab = tab,
                filter = current.filter,
                // La recherche classe par pertinence, et cherche dans tout le carnet, « avec qui » compris.
                sortable = !searching,
                people = if (tried && !searching) current.people else emptyList(),
                withPerson = current.withPerson,
                tried = tried,
                viewModel = viewModel,
            )
        }
        if (current.filter.active && !searching) {
            FilterSummary(items.size, tab.total, viewModel::clearFilters)
        }
        if (searching) {
            results?.let { SearchResultList(it, rows) }
            return@Column
        }
        when {
            // Un autre filtre ou un autre tri repart du haut ; au retour d'une fiche, on retrouve sa place.
            items.isNotEmpty() -> key(current.filter, tab.sort, current.withPerson?.id) { RestaurantList(items, tried, rows) }
            current.filter.active -> EmptyState(stringResource(R.string.filter_none_match), "")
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

/** Le tri, « avec qui », puis un filtre par champ rempli dans l'onglet (AJI-68), dans une rangée qui défile. */
@Composable
private fun FilterBar(
    tab: TabView,
    filter: RestaurantFilter,
    sortable: Boolean,
    people: List<PersonSummary>,
    withPerson: PersonSummary?,
    tried: Boolean,
    viewModel: RestaurantListViewModel,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (sortable) SortChip(tab.sort, tried) { viewModel.sort(tried, it) }
        if (people.isNotEmpty()) PersonFilter(people, withPerson, viewModel::filterWith)
        FilterField.entries.forEach { field ->
            val values = tab.options[field].orEmpty()
            if (values.isNotEmpty() || filter.keys(field).isNotEmpty()) {
                FieldFilter(field, values, filter.keys(field), viewModel::toggleFilter, viewModel::clearFilter)
            }
        }
    }
}

@Composable
private fun SortChip(sort: RestaurantSort, tried: Boolean, onSort: (RestaurantSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = sort != RestaurantSort.default(tried),
            onClick = { open = true },
            label = { Text(stringResource(R.string.sort_label, stringResource(sortLabel(sort)))) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Sans visite, « À tester » n'a pas de note.
            RestaurantSort.entries.filter { tried || it != RestaurantSort.SCORE }.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(stringResource(sortLabel(choice))) },
                    trailingIcon = if (choice == sort) ({ Icon(Icons.Filled.Check, contentDescription = null) }) else null,
                    onClick = {
                        open = false
                        onSort(choice)
                    },
                )
            }
        }
    }
}

@StringRes
private fun sortLabel(sort: RestaurantSort): Int = when (sort) {
    RestaurantSort.NEWEST -> R.string.sort_newest
    RestaurantSort.OLDEST -> R.string.sort_oldest
    RestaurantSort.NAME -> R.string.sort_name
    RestaurantSort.SCORE -> R.string.sort_score
}

/** Un champ : ses valeurs à cocher ; le menu reste ouvert pour en cocher plusieurs. */
@Composable
private fun FieldFilter(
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
    Box {
        FilterChip(
            selected = keys.isNotEmpty(),
            onClick = { open = true },
            label = { Text(label) },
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
                    text = { Text(stringResource(R.string.filter_value_count, valueLabel(field, value), value.count)) },
                    leadingIcon = { Checkbox(checked = value.key in keys, onCheckedChange = null) },
                    onClick = { onToggle(field, value.key) },
                )
            }
        }
    }
}

@StringRes
private fun fieldName(field: FilterField): Int = when (field) {
    FilterField.CUISINE -> R.string.restaurant_cuisine
    FilterField.DISTRICT -> R.string.restaurant_district
    FilterField.PRICE -> R.string.restaurant_price
    FilterField.TAG -> R.string.restaurant_tags
    FilterField.RECOMMENDED_BY -> R.string.restaurant_recommended_by
}

@Composable
private fun valueLabel(field: FilterField, value: FilterValue): String = when {
    value.key.isEmpty() && field == FilterField.CUISINE -> stringResource(R.string.filter_without_cuisine)
    value.key.isEmpty() -> stringResource(R.string.filter_unset)
    field == FilterField.PRICE -> priceLabel(value.key.toInt())
    else -> value.label
}

/** « 12 restos sur 340 » et de quoi tout effacer. */
@Composable
private fun FilterSummary(shown: Int, total: Int, onClear: () -> Unit) {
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
            TextButton(onClick = onCuisine, enabled = !selection.busy) { Text(stringResource(R.string.selection_cuisine)) }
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
