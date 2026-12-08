package app.ajimi.ui.restaurant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.dish.TastedDish
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.restaurant.Tags
import app.ajimi.domain.visit.Money
import app.ajimi.ui.components.ScoreRow

@Composable
fun RestaurantDetailScreen(
    onEdit: (String) -> Unit,
    onAddVisit: (String) -> Unit,
    onEditVisit: (restaurantId: String, visitId: String) -> Unit,
    onDish: (visitId: String, dishId: String?) -> Unit,
    onGone: () -> Unit,
    viewModel: RestaurantDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var visitToDelete by rememberSaveable { mutableStateOf<String?>(null) }

    when (val current = state) {
        RestaurantDetailState.Loading -> Unit
        RestaurantDetailState.Gone -> LaunchedEffect(Unit) { onGone() }
        is RestaurantDetailState.Loaded -> {
            val id = current.restaurant.id
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RestaurantInfo(current.restaurant, current.average)
                if (current.tastedDishes.isNotEmpty()) TastedDishesSection(current.tastedDishes)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onEdit(id) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.edit)) }
                    OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.delete))
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.visits), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Button(onClick = { onAddVisit(id) }) { Text(stringResource(R.string.visit_add)) }
                }
                if (current.visits.isEmpty()) {
                    Text(stringResource(R.string.visits_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                current.visits.forEach { visit ->
                    VisitCard(
                        visit,
                        onRate = { score -> viewModel.rate(visit.visit.id, score) },
                        onEdit = { onEditVisit(id, visit.visit.id) },
                        onDish = { dishId -> onDish(visit.visit.id, dishId) },
                        onDelete = { visitToDelete = visit.visit.id },
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = R.string.restaurant_delete_title,
            body = R.string.restaurant_delete_body,
            onConfirm = {
                confirmDelete = false
                viewModel.delete(onGone)
            },
            onDismiss = { confirmDelete = false },
        )
    }
    visitToDelete?.let { visitId ->
        ConfirmDialog(
            title = R.string.visit_delete_title,
            body = R.string.visit_delete_body,
            onConfirm = {
                visitToDelete = null
                viewModel.deleteVisit(visitId)
            },
            onDismiss = { visitToDelete = null },
        )
    }
}

@Composable
private fun RestaurantInfo(restaurant: RestaurantEntity, average: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(restaurant.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (average != null) {
                Text(
                    stringResource(R.string.average_out_of_ten, Ranking.format(average)),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Field(R.string.restaurant_address, restaurant.address)
        Field(R.string.restaurant_district, restaurant.district)
        Field(R.string.restaurant_cuisine, restaurant.cuisine)
        Field(R.string.restaurant_price, restaurant.priceLevel?.let(::priceLabel).orEmpty())
        Field(R.string.restaurant_tags, Tags.format(restaurant.tags))
        Field(R.string.restaurant_recommended_by, restaurant.recommendedBy)
        Field(R.string.restaurant_note, restaurant.note)
    }
}

@Composable
private fun VisitCard(
    visit: VisitUi,
    onRate: (Int?) -> Unit,
    onEdit: () -> Unit,
    onDish: (String?) -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val price = visit.visit.pricePaidCents?.let { " · ${Money.format(it)}" }.orEmpty()
                Text(
                    formatDay(visit.visit.dateEpochDay) + price,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                visit.average?.let {
                    Text(stringResource(R.string.average_out_of_ten, Ranking.format(it)), color = MaterialTheme.colorScheme.primary)
                }
            }
            if (visit.people.isNotEmpty()) {
                Text(
                    stringResource(R.string.visit_with, visit.people.joinToString(", ")),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (visit.visit.comment.isNotEmpty()) Text(visit.visit.comment)

            val scores = scoresText(visit.myScore, visit.others)
            if (scores.isNotEmpty()) Text(scores, style = MaterialTheme.typography.bodyMedium)

            Text(stringResource(R.string.your_score), style = MaterialTheme.typography.labelMedium)
            ScoreRow(selected = visit.myScore, onSelect = onRate)

            if (visit.dishes.isNotEmpty()) {
                Text(stringResource(R.string.dishes), style = MaterialTheme.typography.labelMedium)
                visit.dishes.forEach { dish -> DishRow(dish, onClick = { onDish(dish.dish.id) }) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onDish(null) }) { Text(stringResource(R.string.dish_add)) }
                TextButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
        }
    }
}

/** « toi 9, Sarah 6 » */
@Composable
private fun scoresText(myScore: Int?, others: List<MemberScore>): String = buildList {
    myScore?.let { add(stringResource(R.string.score_you, it)) }
    others.forEach { add(stringResource(R.string.score_member, it.name.ifEmpty { "?" }, it.score)) }
}.joinToString(", ")

@Composable
private fun DishRow(dish: DishUi, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(dish.dish.name) },
        supportingContent = {
            val line = listOf(scoresText(dish.myScore, dish.others), dish.dish.comment).filter { it.isNotEmpty() }.joinToString(" — ")
            if (line.isNotEmpty()) Text(line)
        },
        trailingContent = {
            dish.average?.let { Text(stringResource(R.string.average_out_of_ten, Ranking.format(it)), color = MaterialTheme.colorScheme.primary) }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Les plats déjà goûtés, toutes visites confondues : ce qu'on reprendra (ou pas). */
@Composable
private fun TastedDishesSection(dishes: List<TastedDish>) {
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

@Composable
internal fun ConfirmDialog(title: Int, body: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Un champ de la fiche, caché s'il est vide. */
@Composable
private fun Field(label: Int, value: String) {
    if (value.isEmpty()) return
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
