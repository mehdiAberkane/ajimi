package app.ajimi.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.stats.MonthBudget
import app.ajimi.domain.stats.PersonalStats
import app.ajimi.domain.visit.Money
import app.ajimi.ui.components.EmptyState

@Composable
fun StatsScreen(onOpen: (String) -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val stats = state.stats ?: return
    if (stats.isEmpty) {
        EmptyState(stringResource(R.string.stats_title), stringResource(R.string.stats_empty))
        return
    }
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section(R.string.stats_budget) {
            BudgetLine(R.string.stats_this_month, stats.thisMonth)
            BudgetLine(R.string.stats_last_month, stats.lastMonth)
        }
        if (stats.cuisines.isNotEmpty()) {
            Section(R.string.stats_cuisines) {
                stats.cuisines.forEach { c ->
                    Row {
                        Text(c.cuisine, modifier = Modifier.weight(1f))
                        Text(pluralStringResource(R.plurals.visit_count, c.visits, c.visits))
                    }
                }
            }
        }
        Section(R.string.stats_top) {
            if (stats.top.isEmpty()) Text(stringResource(R.string.stats_top_empty))
            stats.top.forEachIndexed { index, r ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(r.restaurantId) }.padding(vertical = 4.dp)) {
                    Text("${index + 1}.", modifier = Modifier.width(32.dp))
                    Text(r.name, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.average_out_of_ten, Ranking.format(r.average)), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        // Seul dans le carnet : rien à comparer, la section n'a pas lieu d'être.
        if (state.others.isNotEmpty()) Gaps(stats, state.others, onOpen)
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
                    Money.format(budget.totalCents),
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
        Text(pluralStringResource(R.plurals.stats_gap_average, stats.sharedRestaurants, Ranking.format(gap), stats.sharedRestaurants))
        if (stats.disagreements.isNotEmpty()) {
            Text(stringResource(R.string.stats_disagreements), style = MaterialTheme.typography.labelLarge)
            stats.disagreements.forEach { d ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(d.restaurantId) }.padding(vertical = 4.dp)) {
                    Text(d.name, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(
                            R.string.stats_disagreement_line,
                            Ranking.format(d.mine),
                            othersLabel,
                            Ranking.format(d.theirs),
                        ),
                    )
                }
            }
        }
    }
}
