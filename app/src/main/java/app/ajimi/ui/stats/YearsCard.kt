package app.ajimi.ui.stats

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.stats.YearComparison
import app.ajimi.domain.stats.YearLine
import app.ajimi.ui.components.Shown

/** Les textes d'une année, sous sa barre. */
internal object YearLineText {
    fun title(context: Context, line: YearLine, thisYear: Int): String =
        if (line.year == thisYear) context.getString(R.string.years_current, line.year) else line.year.toString()

    fun details(context: Context, line: YearLine): List<String> = buildList {
        val res = context.resources
        if (line.visits == 0) {
            add(context.getString(R.string.years_no_visit))
            return@buildList
        }
        add(
            context.getString(
                R.string.year_summary,
                res.getQuantityString(R.plurals.visit_count, line.visits, line.visits),
                res.getQuantityString(R.plurals.year_restaurants, line.restaurants, line.restaurants),
                res.getQuantityString(R.plurals.year_discoveries, line.discoveries, line.discoveries),
            ),
        )
        line.averageSpendCents?.let { add(context.getString(R.string.year_budget, Shown.money(line.totalSpentCents), Shown.money(it))) }
        line.averageScore?.let { add(context.getString(R.string.years_score, Shown.score(it))) }
    }
}

/** « D'une année à l'autre » (AJI-167) : une barre et une ligne par année. Rien à comparer avec une seule année. */
@Composable
internal fun YearsCard(comparison: YearComparison, thisYear: Int, onSelect: (Int) -> Unit) {
    if (comparison.lines.size < 2) return
    val context = LocalContext.current
    var budget by rememberSaveable { mutableStateOf(false) }
    val priced = comparison.lines.any { it.pricedVisits > 0 }
    fun value(line: YearLine): Long = if (budget && priced) line.totalSpentCents else line.visits.toLong()
    val max = comparison.lines.maxOf(::value).coerceAtLeast(1)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.years_title), style = MaterialTheme.typography.titleMedium)
            if (priced) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!budget, { budget = false }, { Text(stringResource(R.string.stats_visits)) })
                    FilterChip(budget, { budget = true }, { Text(stringResource(R.string.years_budget)) })
                }
            }
            comparison.lines.forEach { line ->
                // Une année sans visite n'a pas de bilan à ouvrir. Toute la ligne se lit d'un bloc au lecteur d'écran.
                val row = if (line.visits >
                    0
                ) {
                    Modifier.clickable { onSelect(line.year) }
                } else {
                    Modifier.semantics(mergeDescendants = true) {}
                }
                Column(row.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(YearLineText.title(context, line, thisYear), style = MaterialTheme.typography.titleSmall)
                    if (value(line) > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth(value(line).toFloat() / max)
                                .height(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    YearLineText.details(context, line).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            val notes = listOfNotNull(
                stringResource(R.string.years_budget_note).takeIf { comparison.lines.any { it.pricedVisits in 1..<it.visits } },
                comparison.undated.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.years_undated, it, it) },
            )
            notes.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
