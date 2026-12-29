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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.RestaurantFilter
import app.ajimi.domain.restaurant.RestaurantSort
import app.ajimi.domain.search.SearchExcerpt
import app.ajimi.domain.search.SearchField
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.components.PhotoThumbnail
import app.ajimi.ui.components.Shown
import app.ajimi.ui.components.SpokenText
import app.ajimi.ui.components.announcedAsCheckbox
import app.ajimi.ui.components.spokenPrice
import app.ajimi.ui.cuisine.CuisineDialog

/**
 * Tous les restos du carnet, ou seulement « À tester » ou « Testés » (AJI-169).
 * Un appui long coche un resto : on peut alors en cocher d'autres et leur donner un type de cuisine d'un coup (AJI-69).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestaurantListScreen(onOpen: (String) -> Unit, onNearby: () -> Unit, viewModel: RestaurantListViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state ?: return
    val tried = current.tried
    val tab = current.tab
    val items = tab.items
    val filtering = tried == true && current.withPerson != null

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
            StatusFilter(tried, viewModel::toggleTried)
            FilterBar(
                tab = tab,
                filter = current.filter,
                // La recherche classe par pertinence, et cherche dans tout le carnet, « avec qui » compris.
                sortable = !searching,
                people = if (tried == true && !searching) current.people else emptyList(),
                withPerson = current.withPerson,
                tried = tried,
                viewModel = viewModel,
                // Les restos à tester autour de moi (AJI-15), sur un écran à part.
                onNearby = if (tried != true && !searching && !selection.active) onNearby else null,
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
            items.isNotEmpty() -> key(tried, current.filter, tab.sort, current.withPerson?.id) {
                RestaurantList(items, labelled = tried == null, rows)
            }
            current.filter.active -> EmptyState(stringResource(R.string.filter_none_match), "")
            filtering -> EmptyState(stringResource(R.string.filter_empty), "")
            else -> EmptyLists(tried == true)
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

/** Les deux filtres principaux, sur toute la largeur : un seul à la fois, et le retoucher montre à nouveau tout le carnet. */
@Composable
private fun StatusFilter(tried: Boolean?, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple(false, R.string.tab_to_try, Icons.Outlined.Place),
            Triple(true, R.string.tab_tried, Icons.Outlined.CheckCircle),
        ).forEach { (value, label, icon) ->
            FilterChip(
                selected = tried == value,
                onClick = { onToggle(value) },
                label = { Text(stringResource(label), style = MaterialTheme.typography.titleSmall) },
                leadingIcon = { Icon(icon, contentDescription = null) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
        }
    }
}

/** Le tri, « avec qui », puis un filtre par champ rempli dans la liste (AJI-68), dans une rangée qui défile. */
@Composable
private fun FilterBar(
    tab: TabView,
    filter: RestaurantFilter,
    sortable: Boolean,
    people: List<PersonSummary>,
    withPerson: PersonSummary?,
    tried: Boolean?,
    viewModel: RestaurantListViewModel,
    onNearby: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onNearby != null) {
            AssistChip(onClick = onNearby, label = { Text(stringResource(R.string.nearby_title)) })
        }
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
private fun SortChip(sort: RestaurantSort, tried: Boolean?, onSort: (RestaurantSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = sort != RestaurantSort.default(tried),
            onClick = { open = true },
            label = { Text(stringResource(R.string.sort_label, stringResource(sortLabel(sort)))) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Sans visite, « À tester » n'a pas de note.
            RestaurantSort.entries.filter { tried != false || it != RestaurantSort.SCORE }.forEach { choice ->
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
                    labelled = true,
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
    SearchField.OPINION -> R.string.search_in_opinion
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
private fun RestaurantList(items: List<RestaurantSummary>, labelled: Boolean, rows: RowActions) {
    // Place en bas pour que le bouton « + » ne cache pas le dernier resto.
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        items(items, key = { it.restaurant.id }) { summary ->
            val id = summary.restaurant.id
            RestaurantRow(summary, labelled, Modifier.restaurantClicks(id, rows), rows.selection?.contains(id))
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

/** @param labelled la liste mélange les deux : un resto sans visite y porte « À tester », là où les autres ont leur note. */
@Composable
internal fun RestaurantRow(
    summary: RestaurantSummary,
    labelled: Boolean,
    modifier: Modifier,
    selected: Boolean?,
    excerpt: SearchExcerpt? = null,
) {
    val r = summary.restaurant
    val tried = summary.visitCount > 0
    ListItem(
        headlineContent = { Text(r.name) },
        // La case n'a pas d'action propre : toute la ligne coche, et la lit pour un lecteur d'écran.
        leadingContent = selected?.let { checked -> { Checkbox(checked = checked, onCheckedChange = null) } }
            ?: summary.coverSha256?.let { sha -> { PhotoThumbnail(sha, 48.dp) } },
        supportingContent = {
            val details = listOfNotNull(
                r.cuisine.takeIf { it.isNotEmpty() },
                r.district.takeIf { it.isNotEmpty() },
                r.priceLevel?.let(::priceLabel),
            ).joinToString(" · ")
            val visits = if (tried) pluralStringResource(R.plurals.visit_count, summary.visitCount, summary.visitCount) else null
            val line = listOfNotNull(details.takeIf { it.isNotEmpty() }, visits).joinToString(" — ")
            val status = placeStatusLabel(r.status)?.let { stringResource(it) } ?: closedToday(r.closures)
            if (line.isNotEmpty() || status != null || excerpt != null) {
                Column {
                    if (line.isNotEmpty()) {
                        val spoken = listOfNotNull(
                            r.cuisine.takeIf { it.isNotEmpty() },
                            r.district.takeIf { it.isNotEmpty() },
                            r.priceLevel?.let { spokenPrice(it) },
                            visits,
                        ).joinToString(", ")
                        SpokenText(line, if (r.priceLevel == null) line else spoken)
                    }
                    excerpt?.let {
                        Text(
                            stringResource(R.string.search_excerpt, stringResource(fieldLabel(it.field)), it.text),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        trailingContent = {
            if (tried) {
                AverageScore(summary.averageScore, MaterialTheme.typography.titleMedium)
            } else if (labelled) {
                Text(stringResource(R.string.tab_to_try), style = MaterialTheme.typography.labelMedium)
            }
        },
        modifier = if (selected != null) modifier.announcedAsCheckbox(selected) else modifier,
    )
}

/** « 7,5/10 », ou un tiret que le lecteur d'écran lit « pas encore noté ». */
@Composable
internal fun AverageScore(average: Double?, style: TextStyle = LocalTextStyle.current) {
    val notRated = stringResource(R.string.not_rated)
    Text(
        average?.let { stringResource(R.string.average_out_of_ten, Shown.score(it)) } ?: "–",
        if (average == null) Modifier.semantics { contentDescription = notRated } else Modifier,
        style = style,
        color = MaterialTheme.colorScheme.primary,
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
