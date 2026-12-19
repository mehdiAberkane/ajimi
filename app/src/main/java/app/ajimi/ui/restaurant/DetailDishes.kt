package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.dish.RecommendedDish
import app.ajimi.domain.dish.TastedDish
import app.ajimi.domain.restaurant.Ranking

/** « Prends le… » : les plats que vous aimez, mis en avant en haut de la fiche. */
@Composable
internal fun RecommendedSection(dishes: List<RecommendedDish>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.dishes_recommended), style = MaterialTheme.typography.titleMedium)
            dishes.forEach { dish ->
                Row {
                    Text(dish.name, modifier = Modifier.weight(1f))
                    val both = if (dish.members >= 2) stringResource(R.string.dishes_recommended_both) + " · " else ""
                    Text(both + stringResource(R.string.average_out_of_ten, Ranking.format(dish.average)))
                }
            }
        }
    }
}

/** Les plats déjà goûtés, toutes visites confondues : ce qu'on reprendra (ou pas). */
@Composable
internal fun TastedDishesSection(dishes: List<TastedDish>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.dishes_tasted), style = MaterialTheme.typography.titleMedium)
        dishes.forEach { dish ->
            Row {
                val times = if (dish.times > 1) " ×${dish.times}" else ""
                Text(dish.name + times, modifier = Modifier.weight(1f))
                Text(
                    dish.average?.let { stringResource(R.string.average_out_of_ten, Ranking.format(it)) } ?: "–",
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
