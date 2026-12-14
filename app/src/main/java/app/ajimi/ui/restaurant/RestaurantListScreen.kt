package app.ajimi.ui.restaurant

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.ajimi.data.local.PersonSummary
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.search.SearchExcerpt
import app.ajimi.domain.search.SearchField
import app.ajimi.ui.components.EmptyState

/** La liste « À tester » ([tried] faux) ou « Testés » ([tried] vrai). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestaurantListScreen(
    tried: Boolean,
    onOpen: (String) -> Unit,
    viewModel: RestaurantListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state ?: return
    val items = if (tried) current.lists.tried else current.lists.toTry
    val filtering = tried && current.withPerson != null

    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    // Retour ferme le clavier, puis la recherche, puis l'appli.
    BackHandler(enabled = query.isNotEmpty() && !WindowInsets.isImeVisible) { viewModel.search("") }

    Column {
        if (current.hasRestaurants || query.isNotEmpty()) SearchField(query, viewModel::search)
        if (query.isNotBlank()) {
            results?.let { SearchResultList(it, onOpen) }
            return@Column
        }
        if (tried && current.people.isNotEmpty()) {
            PersonFilter(current.people, current.withPerson, viewModel::filterWith)
        }
        when {
            items.isNotEmpty() -> RestaurantList(items, tried, onOpen)
            filtering -> EmptyState(stringResource(R.string.filter_empty), "")
            else -> EmptyLists(tried)
        }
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
private fun SearchResultList(results: SearchResults, onOpen: (String) -> Unit) {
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
                val open = { onOpen(summary.restaurant.id) }
                RestaurantRow(summary, tried = summary.visitCount > 0, Modifier.clickable(onClick = open), excerpt)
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
private fun RestaurantList(items: List<RestaurantSummary>, tried: Boolean, onOpen: (String) -> Unit) {
    // Place en bas pour que le bouton « + » ne cache pas le dernier resto.
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        items(items, key = { it.restaurant.id }) { summary ->
            RestaurantRow(summary, tried, Modifier.clickable { onOpen(summary.restaurant.id) })
            HorizontalDivider()
        }
    }
}

/** Filtre « restos où on est allés avec X ». */
@Composable
private fun PersonFilter(people: List<PersonSummary>, selected: PersonSummary?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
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
private fun RestaurantRow(summary: RestaurantSummary, tried: Boolean, modifier: Modifier, excerpt: SearchExcerpt? = null) {
    val r = summary.restaurant
    ListItem(
        headlineContent = { Text(r.name) },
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
