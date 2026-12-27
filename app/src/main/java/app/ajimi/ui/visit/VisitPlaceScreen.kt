package app.ajimi.ui.visit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R

/** « Nouvelle visite » depuis l'icône (AJI-158) : dans quel resto ? */
@Composable
fun VisitPlaceScreen(onPick: (String) -> Unit, onAdd: () -> Unit, viewModel: VisitPlaceViewModel = hiltViewModel()) {
    val places by viewModel.places.collectAsStateWithLifecycle()
    Column(Modifier.imePadding()) {
        OutlinedTextField(
            value = viewModel.query,
            onValueChange = { viewModel.query = it },
            label = { Text(stringResource(R.string.visit_place_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn {
            items(places.orEmpty(), key = { it.choice.id }) { place ->
                ListItem(
                    headlineContent = { Text(place.choice.name) },
                    supportingContent = place.hint?.let { hint ->
                        {
                            Text(
                                stringResource(
                                    when (hint) {
                                        PlaceHint.TODAY -> R.string.visit_place_today
                                        PlaceHint.LAST_OPENED -> R.string.visit_place_last
                                    },
                                ),
                            )
                        }
                    },
                    modifier = Modifier.clickable { onPick(place.choice.id) },
                )
                HorizontalDivider()
            }
            if (places != null) {
                item {
                    TextButton(onClick = onAdd, modifier = Modifier.padding(8.dp)) { Text(stringResource(R.string.restaurant_add)) }
                }
            }
        }
    }
}
