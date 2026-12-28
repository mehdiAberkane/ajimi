package app.ajimi.ui.nearby

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.geo.Nearby
import app.ajimi.ui.components.EmptyState
import app.ajimi.ui.components.Shown
import app.ajimi.ui.restaurant.priceLabel

@Composable
fun NearbyScreen(onOpen: (String) -> Unit, viewModel: NearbyViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.locate() else viewModel.denied()
    }
    fun locate() = if (viewModel.hasPermission()) viewModel.locate() else ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    LaunchedEffect(Unit) { locate() }

    Column {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = ::locate, enabled = state.locating != Locating.IN_PROGRESS) {
                Text(stringResource(R.string.nearby_refresh))
            }
            Nearby.RADII_KM.forEach { km ->
                FilterChip(
                    selected = km == state.radiusKm,
                    onClick = { viewModel.setRadius(km) },
                    label = { Text(stringResource(R.string.nearby_radius, km)) },
                )
            }
        }
        if (state.locating == Locating.IN_PROGRESS) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        when (state.locating) {
            Locating.DENIED -> EmptyState(stringResource(R.string.nearby_denied), stringResource(R.string.nearby_denied_hint))
            Locating.UNAVAILABLE -> if (state.rows.isEmpty()) {
                EmptyState(stringResource(R.string.nearby_unavailable), stringResource(R.string.nearby_unavailable_hint))
            } else {
                Results(state, onOpen)
            }
            Locating.WAITING, Locating.IN_PROGRESS -> if (state.rows.isNotEmpty()) {
                Results(state, onOpen)
            } else {
                Text(
                    stringResource(R.string.nearby_locating),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            Locating.FOUND -> Results(state, onOpen)
        }
    }
}

@Composable
private fun Results(state: NearbyState, onOpen: (String) -> Unit) {
    LazyColumn {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(
                    pluralStringResource(R.plurals.nearby_count, state.rows.size, state.rows.size, state.radiusKm),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (state.rows.any { it.approximate }) {
                    Text(
                        stringResource(R.string.nearby_approximate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.withoutPosition > 0) {
                    Text(
                        pluralStringResource(R.plurals.nearby_without_position, state.withoutPosition, state.withoutPosition),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (state.rows.isEmpty()) {
            item { EmptyState(stringResource(R.string.nearby_none), stringResource(R.string.nearby_none_hint)) }
        }
        items(state.rows, key = { it.summary.restaurant.id }) { row ->
            val r = row.summary.restaurant
            ListItem(
                headlineContent = { Text(r.name) },
                supportingContent = {
                    val details = listOfNotNull(
                        r.cuisine.takeIf { it.isNotEmpty() },
                        r.district.takeIf { it.isNotEmpty() },
                        r.priceLevel?.let(::priceLabel),
                    ).joinToString(" · ")
                    if (details.isNotEmpty()) Text(details)
                },
                trailingContent = {
                    Text(
                        Shown.distance(row.distanceKm, row.approximate),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
                modifier = Modifier.clickable { onOpen(r.id) },
            )
        }
    }
}
