package app.ajimi.ui.restaurant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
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
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.ui.components.EmptyState

/** La liste « À tester » ([tried] faux) ou « Testés » ([tried] vrai). */
@Composable
fun RestaurantListScreen(
    tried: Boolean,
    onOpen: (String) -> Unit,
    viewModel: RestaurantListViewModel = hiltViewModel(),
) {
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    val items = lists?.let { if (tried) it.tried else it.toTry } ?: return

    if (items.isEmpty()) {
        if (tried) {
            EmptyState(stringResource(R.string.tried_empty_title), stringResource(R.string.tried_empty_body))
        } else {
            EmptyState(stringResource(R.string.to_try_empty_title), stringResource(R.string.to_try_empty_body))
        }
        return
    }

    // Place en bas pour que le bouton « + » ne cache pas le dernier resto.
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        items(items, key = { it.restaurant.id }) { summary ->
            RestaurantRow(summary, tried, Modifier.clickable { onOpen(summary.restaurant.id) })
            HorizontalDivider()
        }
    }
}

@Composable
private fun RestaurantRow(summary: RestaurantSummary, tried: Boolean, modifier: Modifier) {
    val r = summary.restaurant
    ListItem(
        headlineContent = { Text(r.name) },
        supportingContent = {
            val details = listOfNotNull(
                r.cuisine.takeIf { it.isNotEmpty() },
                r.district.takeIf { it.isNotEmpty() },
                r.priceLevel?.let(::priceLabel),
            ).joinToString(" · ")
            val visits = if (tried) pluralStringResource(R.plurals.visit_count, summary.visitCount, summary.visitCount) else null
            val line = listOfNotNull(details.takeIf { it.isNotEmpty() }, visits).joinToString(" — ")
            if (line.isNotEmpty()) Text(line)
        },
        trailingContent = {
            if (tried) {
                Text(
                    summary.averageScore?.let { stringResource(R.string.average_out_of_ten, Ranking.format(it)) } ?: "–",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        modifier = modifier,
    )
}

/** 1 → « € », 4 → « €€€€ ». */
fun priceLabel(level: Int): String = "€".repeat(level.coerceIn(1, 4))
