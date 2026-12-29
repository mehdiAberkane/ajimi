package app.ajimi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.person.Diet
import app.ajimi.domain.person.Diets

internal fun dietLabel(diet: Diet): Int = when (diet) {
    Diet.VEGETARIAN -> R.string.diet_vegetarian
    Diet.VEGAN -> R.string.diet_vegan
    Diet.GLUTEN_FREE -> R.string.diet_gluten_free
    Diet.LACTOSE_FREE -> R.string.diet_lactose_free
    Diet.NUT_FREE -> R.string.diet_nut_free
    Diet.SEAFOOD_FREE -> R.string.diet_seafood_free
    Diet.HALAL -> R.string.diet_halal
    Diet.KOSHER -> R.string.diet_kosher
}

/** « Végétarien, sans gluten », dans la langue de l'app ; vide sans régime connu. */
@Composable
internal fun dietNames(codes: List<String>): String = Diets.known(codes).map { stringResource(dietLabel(it)) }.joinToString(", ")

/** Les régimes d'une personne ou d'un resto (AJI-163), un appui par régime. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DietChips(title: Int, help: Int, codes: List<String>, onToggle: (Diet) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Diet.entries.forEach { diet ->
            FilterChip(selected = diet.wire in codes, onClick = { onToggle(diet) }, label = { Text(stringResource(dietLabel(diet))) })
        }
    }
    Text(stringResource(help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
