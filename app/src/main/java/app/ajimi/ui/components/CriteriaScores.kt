package app.ajimi.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.visit.Criterion

@StringRes
fun criterionLabel(criterion: Criterion): Int = when (criterion) {
    Criterion.FOOD -> R.string.criterion_food
    Criterion.SERVICE -> R.string.criterion_service
    Criterion.MOOD -> R.string.criterion_mood
    Criterion.CALM -> R.string.criterion_calm
    Criterion.VALUE -> R.string.criterion_value
}

/** Mes notes par critère, repliées par défaut : noter reste l'affaire d'un seul appui. */
@Composable
fun CriteriaScores(mine: Map<Criterion, Int>, onScore: (Criterion, Int?) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { open = !open }) {
            Text(stringResource(if (open) R.string.criteria_hide else R.string.criteria_show))
        }
        if (open) {
            Criterion.entries.forEach { criterion ->
                val label = stringResource(criterionLabel(criterion))
                Text(label, style = MaterialTheme.typography.labelMedium)
                ScoreRow(label, selected = mine[criterion], onSelect = { onScore(criterion, it) })
            }
        }
    }
}

/** « Cuisine 8 · Calme 6,5 » : les moyennes des membres ; rien si aucun critère n'est noté. */
@Composable
fun CriteriaAverages(averages: Map<Criterion, Double>, modifier: Modifier = Modifier) {
    if (averages.isEmpty()) return
    val parts = averages.map { (criterion, average) -> "${stringResource(criterionLabel(criterion))} ${Ranking.format(average)}" }
    Text(
        parts.joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
