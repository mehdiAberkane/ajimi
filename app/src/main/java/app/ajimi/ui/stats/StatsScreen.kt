package app.ajimi.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.stats.MonthBudget
import app.ajimi.domain.stats.Overview
import app.ajimi.domain.stats.PersonalStats
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.components.Shown
import app.ajimi.ui.components.touchRow
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun StatsScreen(onOpen: (String) -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cap by viewModel.cap.collectAsStateWithLifecycle()
    val year by viewModel.year.collectAsStateWithLifecycle()
    val stats = state.stats ?: return
    if (stats.isEmpty) {
        EmptyState(stringResource(R.string.stats_title), stringResource(R.string.stats_empty))
        return
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Column(
        Modifier
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        YearReviewCard(year, viewModel::selectYear, onOpen)
        YearsCard(year.comparison, LocalDate.now().year) { chosen ->
            viewModel.selectYear(chosen)
            // Le bilan est juste au-dessus : on y remonte.
            scope.launch { scroll.animateScrollTo(0) }
        }
        Overview(stats.overview)
        Section(R.string.stats_budget) {
            MonthlyCapLine(cap, viewModel::setCap)
            BudgetLine(R.string.stats_this_month, stats.thisMonth)
            BudgetLine(R.string.stats_last_month, stats.lastMonth)
        }
        if (state.invitations.isNotEmpty()) {
            Section(R.string.stats_invitations) {
                val me = stringResource(R.string.opinion_you)
                val someone = stringResource(R.string.someone)
                state.invitations.forEach { i ->
                    Row {
                        Text(if (i.mine) me else i.name.ifEmpty { someone }, modifier = Modifier.weight(1f))
                        Text(pluralStringResource(R.plurals.times_count, i.times, i.times), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        if (stats.cuisines.isNotEmpty()) {
            Section(R.string.stats_cuisines) {
                stats.cuisines.forEach { c ->
                    Row {
                        Text(c.cuisine, modifier = Modifier.weight(1f))
                        Text(
                            stringResource(R.string.stats_cuisine_line, c.restaurants, c.tried),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (stats.overview.ratings > 0) ScoreSpread(stats.scoreSpread)
        Section(R.string.stats_top) {
            if (stats.top.isEmpty()) Text(stringResource(R.string.stats_top_empty))
            stats.top.forEachIndexed { index, r ->
                Row(Modifier.touchRow().clickable { onOpen(r.restaurantId) }, verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}.", modifier = Modifier.width(32.dp))
                    Text(r.name, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.average_out_of_ten, Shown.score(r.average)), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (stats.regulars.isNotEmpty()) {
            Section(R.string.stats_regulars) {
                stats.regulars.forEach { r ->
                    Row(Modifier.touchRow().clickable { onOpen(r.restaurantId) }, verticalAlignment = Alignment.CenterVertically) {
                        Text(r.name, modifier = Modifier.weight(1f))
                        Text(pluralStringResource(R.plurals.visit_count, r.visits, r.visits), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        // Seul dans le carnet : rien à comparer, la section n'a pas lieu d'être.
        if (state.others.isNotEmpty()) Gaps(stats, state.others, onOpen)
    }
}

@Composable
private fun Overview(o: Overview) {
    Section(R.string.stats_overview) {
        Figure(R.string.stats_restaurants, o.restaurants.toString())
        Figure(R.string.stats_to_try, o.toTry.toString())
        Figure(R.string.stats_tried, o.tried.toString())
        Figure(R.string.stats_visits, o.visits.toString())
        o.averageScore?.let {
            Figure(R.string.stats_average_score, stringResource(R.string.stats_average_value, Shown.score(it), o.ratings))
        }
        o.myAverageScore?.let { Figure(R.string.stats_my_average_score, stringResource(R.string.average_out_of_ten, Shown.score(it))) }
        o.averageSpendCents?.let { Figure(R.string.stats_average_spend, Shown.money(it)) }
        o.averagePerPersonCents?.let {
            Figure(R.string.stats_per_person, Shown.money(it))
            Text(
                stringResource(R.string.stats_per_person_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (o.pricedVisits > 0) {
            Figure(R.string.stats_total_spent, Shown.money(o.totalSpentCents))
            if (o.pricedVisits < o.visits) {
                Text(
                    stringResource(R.string.stats_budget_unpriced, o.pricedVisits, o.visits),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Figure(label: Int, value: String) {
    Row {
        Text(stringResource(label), modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

/** Une barre par note, de 10 en haut à 1 en bas, longue comme son nombre de notes. */
@Composable
private fun ScoreSpread(spread: List<Int>) {
    val max = spread.maxOrNull()?.takeIf { it > 0 } ?: return
    Section(R.string.stats_spread) {
        (10 downTo 1).forEach { score ->
            val count = spread[score - 1]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(score.toString(), modifier = Modifier.width(28.dp), style = MaterialTheme.typography.labelLarge)
                Box(Modifier.weight(1f).height(14.dp)) {
                    if (count > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth(count.toFloat() / max)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
                Text(
                    count.toString(),
                    modifier = Modifier.width(40.dp),
                    textAlign = TextAlign.End,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun BudgetLine(label: Int, budget: MonthBudget) {
    Column {
        Row {
            Text(stringResource(label), modifier = Modifier.weight(1f))
            Text(
                stringResource(
                    R.string.stats_budget_line,
                    Shown.money(budget.totalCents),
                    pluralStringResource(R.plurals.visit_count, budget.visits, budget.visits),
                ),
                style = MaterialTheme.typography.titleSmall,
            )
        }
        if (budget.pricedVisits < budget.visits) {
            Text(
                stringResource(R.string.stats_budget_unpriced, budget.pricedVisits, budget.visits),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Gaps(stats: PersonalStats, others: List<String>, onOpen: (String) -> Unit) {
    // Un seul autre membre : son prénom ; plusieurs : « les autres ».
    val othersLabel = others.singleOrNull()?.ifBlank { null } ?: stringResource(R.string.stats_others)
    Section(R.string.stats_gaps) {
        val gap = stats.averageGap
        if (gap == null) {
            Text(stringResource(R.string.stats_gaps_none))
            return@Section
        }
        Text(pluralStringResource(R.plurals.stats_gap_average, stats.sharedRestaurants, Shown.score(gap), stats.sharedRestaurants))
        if (stats.disagreements.isNotEmpty()) {
            Text(stringResource(R.string.stats_disagreements), style = MaterialTheme.typography.labelLarge)
            stats.disagreements.forEach { d ->
                Row(Modifier.touchRow().clickable { onOpen(d.restaurantId) }, verticalAlignment = Alignment.CenterVertically) {
                    Text(d.name, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(
                            R.string.stats_disagreement_line,
                            Shown.score(d.mine),
                            othersLabel,
                            Shown.score(d.theirs),
                        ),
                    )
                }
            }
        }
    }
}
