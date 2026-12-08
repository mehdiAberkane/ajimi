package app.ajimi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.ajimi.domain.visit.Score

/**
 * Une note de 1 à 10 en un seul appui : une rangée de chiffres, pas de curseur.
 * Toucher la note déjà choisie la retire.
 */
@Composable
fun ScoreRow(selected: Int?, onSelect: (Int?) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (score in Score.range) {
            val isSelected = score == selected
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier
                    .weight(1f)
                    .aspectRatio(1f)
                    .clip(CircleShape)
                    .background(if (isSelected) colors.primary else colors.surface)
                    .border(1.dp, if (isSelected) colors.primary else colors.outlineVariant, CircleShape)
                    .selectable(selected = isSelected, role = Role.RadioButton) {
                        onSelect(if (isSelected) null else score)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$score",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) colors.onPrimary else colors.onSurface,
                )
            }
        }
    }
}
