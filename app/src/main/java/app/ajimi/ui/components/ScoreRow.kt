package app.ajimi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.visit.Score

/** Hauteur d'une note : la cible minimale recommandée par Android. La largeur la dépasse, à cinq par rangée. */
private val TARGET = 48.dp
private const val PER_ROW = 5

/**
 * Une note de 1 à 10 en un seul appui : deux rangées de cinq chiffres (AJI-133), pas de curseur.
 * Toucher la note déjà choisie la retire.
 * @param label ce que l'on note, pour le lecteur d'écran : six groupes se suivent quand les critères sont dépliés.
 */
@Composable
fun ScoreRow(label: String, selected: Int?, onSelect: (Int?) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Score.range.chunked(PER_ROW).forEach { scores ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                scores.forEach { score ->
                    ScoreButton(score, score == selected, Modifier.weight(1f)) { onSelect(if (score == selected) null else score) }
                }
            }
        }
    }
}

@Composable
private fun ScoreButton(score: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val spoken = stringResource(R.string.score_spoken, score)
    Box(
        modifier
            .heightIn(min = TARGET)
            .clip(CircleShape)
            .background(if (selected) colors.primary else colors.surface)
            .border(1.dp, if (selected) colors.primary else colors.outlineVariant, CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$score",
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) colors.onPrimary else colors.onSurface,
        )
    }
}
