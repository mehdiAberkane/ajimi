package app.ajimi.ui.tonight

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.person.Diets
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.Status
import app.ajimi.domain.tonight.Tonight
import app.ajimi.domain.tonight.TonightFilter
import app.ajimi.domain.visit.Criterion
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.components.Shown
import app.ajimi.ui.components.SpokenText
import app.ajimi.ui.components.dietNames
import app.ajimi.ui.components.spokenPrice
import app.ajimi.ui.nearby.Locating
import app.ajimi.ui.restaurant.priceLabel
import app.ajimi.ui.stats.capText

/** « Où on mange ce soir ? » : des filtres, les restos qui conviennent, et un tirage au sort. */
@Composable
fun TonightScreen(onOpen: (String) -> Unit, viewModel: TonightViewModel = hiltViewModel()) {
    val loaded by viewModel.state.collectAsStateWithLifecycle()
    val votes by viewModel.votesState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val onVote: (String) -> Unit = { id -> viewModel.vote(id) { Toast.makeText(context, R.string.vote_full, Toast.LENGTH_SHORT).show() } }
    val state = loaded ?: return
    if (state.total == 0) {
        EmptyState(stringResource(R.string.tonight_empty_title), stringResource(R.string.tonight_empty_body))
        return
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.locate() else viewModel.denied()
    }
    // À chaque retour aussi : l'accès a pu être donné dans les réglages d'Android.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (viewModel.shouldAsk()) ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) else viewModel.locateIfNeeded()
    }
    val onLocate = { if (viewModel.hasPermission()) viewModel.locate() else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }

    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Filters(state, viewModel) {
                Radius(
                    state.reach,
                    onRadius = { km ->
                        viewModel.setRadius(km)
                        viewModel.locateIfNeeded()
                    },
                    onLocate = onLocate,
                )
            }
        }
        item { Votes(votes, onOpen, onVote) }
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = viewModel::pick, enabled = state.results.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (state.picked == null) R.string.tonight_random else R.string.tonight_random_again))
                }
                state.picked?.let { Picked(it, onOpen) }
                Text(
                    pluralStringResource(R.plurals.tonight_results, state.results.size, state.results.size),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        items(state.results, key = { it.id }) { c ->
            ListItem(
                headlineContent = { Text(c.name) },
                supportingContent = { details(c).takeIf { it.isNotEmpty() }?.let { Text(it) } },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        c.average?.let { Text(stringResource(R.string.average_out_of_ten, Shown.score(it))) }
                        VoteButton(c.id in votes.mine, onClick = { onVote(c.id) })
                    }
                },
                modifier = Modifier.clickable { onOpen(c.id) },
            )
            HorizontalDivider()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(state: TonightState, viewModel: TonightViewModel, radius: @Composable () -> Unit) {
    val f = state.filter
    val cap by viewModel.cap.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tonight_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (f != TonightFilter()) {
                TextButton(onClick = viewModel::reset) { Text(stringResource(R.string.tonight_reset)) }
            }
        }

        radius()

        if (state.guests.isNotEmpty()) {
            Label(R.string.tonight_guests)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.guests.forEach { p ->
                    val label = stringResource(R.string.tonight_guest, p.name, dietNames(p.diets)).takeIf {
                        Diets.known(p.diets).isNotEmpty()
                    }
                    FilterChip(
                        selected = p.id in f.guests,
                        onClick = { viewModel.toggleGuest(p.id) },
                        label = { Text(label ?: p.name) },
                    )
                }
            }
            if (state.unmarked > 0) Note(pluralStringResource(R.plurals.tonight_unmarked, state.unmarked, state.unmarked))
        }

        Label(R.string.tonight_status)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Status.entries.forEach { status ->
                FilterChip(
                    selected = f.status == status,
                    onClick = { viewModel.status(status) },
                    label = {
                        Text(
                            stringResource(
                                when (status) {
                                    Status.ALL -> R.string.tonight_status_all
                                    Status.TO_TRY -> R.string.tab_to_try
                                    Status.SAFE_BET -> R.string.tonight_status_safe
                                },
                            ),
                        )
                    },
                )
            }
            FilterChip(
                selected = f.openNow,
                onClick = viewModel::toggleOpenNow,
                label = { Text(stringResource(R.string.tonight_open_now)) },
            )
        }

        if (state.criteria.isNotEmpty()) {
            Label(R.string.tonight_criteria)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.criteria.forEach { c ->
                    FilterChip(
                        selected = c in f.criteria,
                        onClick = { viewModel.toggleCriterion(c) },
                        label = { Text(stringResource(wish(c))) },
                    )
                }
            }
        }

        Label(R.string.tonight_budget)
        cap?.let { Note(capText(LocalContext.current, it)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = f.maxPrice == null, onClick = {
                viewModel.maxPrice(null)
            }, label = { Text(stringResource(R.string.tonight_any)) })
            (1..4).forEach { level ->
                FilterChip(
                    selected = f.maxPrice == level,
                    onClick = { viewModel.maxPrice(level) },
                    label = {
                        SpokenText(
                            stringResource(R.string.tonight_up_to, priceLabel(level)),
                            stringResource(R.string.tonight_up_to, spokenPrice(level)),
                        )
                    },
                )
            }
        }

        if (state.lists.isNotEmpty()) {
            Label(R.string.lists_title)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.lists.forEach { l ->
                    FilterChip(selected = l.id in f.lists, onClick = { viewModel.toggleList(l.id) }, label = { Text(l.name) })
                }
            }
        }
        if (state.districts.isNotEmpty()) {
            Label(R.string.restaurant_district)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.districts.forEach { d ->
                    FilterChip(selected = d in f.districts, onClick = { viewModel.toggleDistrict(d) }, label = { Text(d) })
                }
            }
        }
        if (state.cuisines.isNotEmpty()) {
            Label(R.string.restaurant_cuisine)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.cuisines.forEach { c ->
                    FilterChip(selected = c in f.cuisines, onClick = { viewModel.toggleCuisine(c) }, label = { Text(c) })
                }
            }
        }
        if (state.people.isNotEmpty()) {
            Label(R.string.tonight_been_with)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.people.forEach { p ->
                    FilterChip(
                        selected = f.withPerson == p.id,
                        onClick = { viewModel.withPerson(if (f.withPerson == p.id) null else p.id) },
                        label = { Text(p.name) },
                    )
                }
            }
        }
    }
}

/** Jusqu'où chercher (AJI-172), et ce qui manque pour le faire : la position du téléphone, ou celle de certains restos. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Radius(reach: ReachState, onRadius: (Int?) -> Unit, onLocate: () -> Unit) {
    val around = reach.around
    Label(R.string.tonight_radius)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tonight.RADII_KM.forEach { km ->
            FilterChip(
                selected = around.radiusKm == km,
                onClick = { onRadius(km) },
                label = { Text(stringResource(R.string.nearby_radius, km)) },
            )
        }
        FilterChip(
            selected = around.radiusKm == null,
            onClick = { onRadius(null) },
            label = { Text(stringResource(R.string.tonight_everywhere)) },
        )
    }
    if (around.radiusKm == null) return
    if (around.searching) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Note(stringResource(R.string.nearby_locating))
    }
    val problem = when (around.locating) {
        Locating.DENIED -> R.string.tonight_denied
        Locating.UNAVAILABLE -> if (around.here == null) R.string.tonight_unavailable else R.string.tonight_last_position
        else -> null
    }
    if (problem != null) {
        Note(stringResource(problem))
        TextButton(onClick = onLocate) { Text(stringResource(R.string.tonight_locate)) }
    }
    if (reach.farther > 0) Note(pluralStringResource(R.plurals.tonight_farther, reach.farther, reach.farther))
    if (reach.withoutPosition > 0) {
        Note(pluralStringResource(R.plurals.tonight_without_position, reach.withoutPosition, reach.withoutPosition))
    }
}

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun wish(criterion: Criterion): Int = when (criterion) {
    Criterion.FOOD -> R.string.tonight_food
    Criterion.SERVICE -> R.string.tonight_service
    Criterion.MOOD -> R.string.tonight_mood
    Criterion.CALM -> R.string.tonight_calm
    Criterion.VALUE -> R.string.tonight_value
}

/** Le cœur d'un resto : le mettre de côté pour ce soir, ou le retirer (AJI-103). */
@Composable
private fun VoteButton(chosen: Boolean, onClick: () -> Unit) {
    IconToggleButton(checked = chosen, onCheckedChange = { onClick() }) {
        Icon(
            if (chosen) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = stringResource(if (chosen) R.string.vote_remove else R.string.vote_add),
            tint = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Les choix de chacun pour ce soir, les communs en avant ; rien tant que personne n'a voté. */
@Composable
private fun Votes(votes: VotesState, onOpen: (String) -> Unit, onVote: (String) -> Unit) {
    if (votes.tally.isEmpty()) return
    val you = stringResource(R.string.vote_you)
    val someone = stringResource(R.string.someone)
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.vote_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.vote_explain),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            votes.tally.forEach { v ->
                val colors = if (v.common) {
                    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                } else {
                    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                }
                Card(onClick = { onOpen(v.restaurantId) }, colors = colors, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(v.name, style = MaterialTheme.typography.titleSmall)
                            if (v.common) {
                                Text(
                                    stringResource(R.string.vote_common),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                stringResource(R.string.vote_by, v.voters.joinToString(", ") { it?.ifEmpty { someone } ?: you }),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        VoteButton(v.mine, onClick = { onVote(v.restaurantId) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Picked(c: Candidate, onOpen: (String) -> Unit) {
    Card(
        onClick = { onOpen(c.id) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.tonight_picked), style = MaterialTheme.typography.labelLarge)
            Text(c.name, style = MaterialTheme.typography.headlineSmall)
            details(c).takeIf { it.isNotEmpty() }?.let { Text(it) }
            c.average?.let { Text(stringResource(R.string.average_out_of_ten, Shown.score(it))) }
        }
    }
}

private fun details(c: Candidate) = listOfNotNull(
    c.cuisine.takeIf { it.isNotEmpty() },
    c.district.takeIf { it.isNotEmpty() },
    c.priceLevel?.let(::priceLabel),
    c.distanceKm?.let { Shown.distance(it, c.position?.approximate == true) },
).joinToString(" · ")
