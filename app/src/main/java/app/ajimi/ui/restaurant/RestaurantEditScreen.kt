package app.ajimi.ui.restaurant

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.places.GoogleInfo
import app.ajimi.domain.geo.NumberProposal
import app.ajimi.domain.geo.Place
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.person.Diets
import app.ajimi.domain.restaurant.PhoneNumber
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.RestaurantError
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.RestaurantInput
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.domain.restaurant.Tags
import app.ajimi.ui.components.ConfirmLeave
import app.ajimi.ui.components.DietChips
import app.ajimi.ui.components.LongForm
import app.ajimi.ui.components.SpokenText
import app.ajimi.ui.components.rememberFieldFocus
import app.ajimi.ui.components.spokenPrice
import app.ajimi.ui.cuisine.CuisineField

@Composable
fun RestaurantEditScreen(
    onSaved: (String) -> Unit,
    onLeave: () -> Unit,
    onOpen: (String) -> Unit,
    viewModel: RestaurantEditViewModel = hiltViewModel(),
) {
    val alreadyThere by viewModel.alreadyThere.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cuisines by viewModel.cuisines.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // La permission de localisation approximative est demandée au premier « Je suis ici », pas avant.
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.locate() else viewModel.locationDenied()
    }
    if (!state.loaded) return
    ConfirmLeave(viewModel.changed, onLeave = onLeave)
    val draft = state.draft
    state.search?.let { search ->
        AddressSearchDialog(
            search,
            onQuery = viewModel::searchQuery,
            onSearch = viewModel::search,
            onChoose = viewModel::choose,
            onDismiss = viewModel::closeSearch,
        )
    }

    val focus = rememberFieldFocus<RestaurantInput>()
    LongForm(
        saveLabel = stringResource(R.string.save),
        onSave = { viewModel.save(onInvalid = focus::show, onSaved = onSaved) },
        busy = state.busy,
        failed = state.failed,
        spacing = 8.dp,
    ) {
        if (viewModel.isNew) {
            OutlinedButton(onClick = viewModel::openGoogle, Modifier.fillMaxWidth()) { Text(stringResource(R.string.google_add)) }
        }
        GoogleInfoCard(state.google, showName = true)
        when {
            state.google is GoogleInfo.Loaded -> Hint(R.string.google_add_copy_name)
            // Un lien court ne dit pas le nom : sans ce mot, la fiche semblerait vide.
            viewModel.isNew && draft.sourceUrl.isNotEmpty() && draft.name.isBlank() -> Hint(R.string.google_add_link_kept)
        }
        TextInput(
            value = draft.name,
            onChange = { v -> viewModel.edit { it.copy(name = v) } },
            label = R.string.restaurant_name,
            max = RestaurantForm.NAME_MAX,
            modifier = focus.on(RestaurantInput.NAME),
            invalid = RestaurantInput.NAME in state.invalid,
            error = when {
                RestaurantError.NAME_REQUIRED in state.errors -> R.string.restaurant_name_required
                else -> null
            },
        )
        alreadyThere?.let { AlreadyThereNote(it, onOpen) }
        TextInput(
            draft.address,
            { v -> viewModel.edit { it.copy(address = v) } },
            R.string.restaurant_address,
            RestaurantForm.ADDRESS_MAX,
            modifier = focus.on(RestaurantInput.ADDRESS),
            invalid = RestaurantInput.ADDRESS in state.invalid,
        )
        state.number?.let { NumberNote(it, onAccept = viewModel::acceptNumber, onRefuse = viewModel::refuseNumber) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = viewModel::openSearch) { Text(stringResource(R.string.address_search)) }
            OutlinedButton(
                onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        viewModel.locate()
                    } else {
                        locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                },
                enabled = state.location != LocationState.LOCATING,
            ) { Text(stringResource(R.string.location_here)) }
        }
        when (state.location) {
            LocationState.IDLE -> Unit
            LocationState.LOCATING -> Hint(R.string.location_locating)
            LocationState.FOUND -> Hint(R.string.location_found)
            LocationState.UNAVAILABLE -> Hint(R.string.location_unavailable)
        }
        TextInput(
            draft.district,
            { v -> viewModel.edit { it.copy(district = v) } },
            R.string.restaurant_district,
            RestaurantForm.SHORT_MAX,
            modifier = focus.on(RestaurantInput.DISTRICT),
            invalid = RestaurantInput.DISTRICT in state.invalid,
        )
        CuisineField(
            draft.cuisine,
            cuisines,
            onChange = { v -> viewModel.edit { it.copy(cuisine = v) } },
            modifier = focus.on(RestaurantInput.CUISINE),
            invalid = RestaurantInput.CUISINE in state.invalid,
        )

        Text(stringResource(R.string.restaurant_price), style = MaterialTheme.typography.labelLarge)
        val levels = listOf(null, 1, 2, 3, 4)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            levels.forEachIndexed { index, level ->
                SegmentedButton(
                    selected = draft.priceLevel == level,
                    onClick = { viewModel.edit { it.copy(priceLevel = level) } },
                    shape = SegmentedButtonDefaults.itemShape(index, levels.size),
                    icon = {},
                ) {
                    val unknown = stringResource(R.string.restaurant_price_unknown)
                    if (level ==
                        null
                    ) {
                        Text("?", Modifier.semantics { contentDescription = unknown })
                    } else {
                        SpokenText(priceLabel(level), spokenPrice(level))
                    }
                }
            }
        }

        TextInput(
            draft.tags,
            { v -> viewModel.edit { it.copy(tags = v) } },
            R.string.restaurant_tags,
            400,
            help = R.string.restaurant_tags_help,
        )
        // Des tags comme les autres, en un appui : utiles le long d'une virée (onglet Carte).
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.tag_terrace, R.string.tag_bike_parking).forEach { label ->
                val tag = stringResource(label)
                FilterChip(
                    selected = Tags.contains(draft.tags, tag),
                    onClick = { viewModel.edit { it.copy(tags = Tags.toggle(it.tags, tag)) } },
                    label = { Text(tag) },
                )
            }
        }
        DietChips(R.string.restaurant_diets, R.string.restaurant_diets_help, draft.diets) { diet ->
            viewModel.edit { it.copy(diets = Diets.toggle(it.diets, diet)) }
        }
        val hoursRead = remember(draft.openingHours) { draft.openingHours.isBlank() || OpeningHours.parse(draft.openingHours) != null }
        TextInput(
            draft.openingHours,
            { v -> viewModel.edit { it.copy(openingHours = v) } },
            R.string.restaurant_hours,
            OpeningHours.MAX_LENGTH,
            modifier = focus.on(RestaurantInput.HOURS),
            invalid = RestaurantInput.HOURS in state.invalid,
            help = if (hoursRead) {
                R.string.restaurant_hours_help
            } else {
                R.string.restaurant_hours_unreadable
            },
        )
        ClosuresField(draft.closures) { v -> viewModel.edit { it.copy(closures = v) } }
        Text(stringResource(R.string.place_status), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val choices = listOf(
                PlaceStatus.OPEN to R.string.place_status_open,
                PlaceStatus.WORKS to R.string.place_status_works,
                PlaceStatus.CLOSED to R.string.place_status_closed_short,
            )
            choices.forEachIndexed { index, (status, label) ->
                SegmentedButton(
                    selected = draft.status == status,
                    onClick = { viewModel.edit { it.copy(status = status) } },
                    shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                    icon = {},
                ) { Text(stringResource(label)) }
            }
        }
        if (!draft.status.isAvailable) Hint(R.string.place_status_help)

        TextInput(
            draft.phone,
            { v -> viewModel.edit { it.copy(phone = v) } },
            R.string.restaurant_phone,
            PhoneNumber.MAX_LENGTH,
            modifier = focus.on(RestaurantInput.PHONE),
            invalid = RestaurantInput.PHONE in state.invalid,
            error = if (RestaurantError.INVALID_PHONE in state.errors) R.string.restaurant_phone_error else null,
            keyboard = KeyboardType.Phone,
        )
        TextInput(
            draft.bookingUrl,
            { v -> viewModel.edit { it.copy(bookingUrl = v.trim()) } },
            R.string.restaurant_booking,
            SharedLink.URL_MAX,
            modifier = focus.on(RestaurantInput.BOOKING),
            invalid = RestaurantInput.BOOKING in state.invalid,
            error = if (RestaurantError.INVALID_BOOKING in state.errors) R.string.restaurant_link_error else null,
            keyboard = KeyboardType.Uri,
        )
        TextInput(
            draft.recommendedBy,
            { v -> viewModel.edit { it.copy(recommendedBy = v) } },
            R.string.restaurant_recommended_by,
            RestaurantForm.SHORT_MAX,
            modifier = focus.on(RestaurantInput.RECOMMENDED_BY),
            invalid = RestaurantInput.RECOMMENDED_BY in state.invalid,
        )
        TextInput(
            draft.note,
            { v -> viewModel.edit { it.copy(note = v) } },
            R.string.restaurant_note,
            RestaurantForm.NOTE_MAX,
            modifier = focus.on(RestaurantInput.NOTE),
            invalid = RestaurantInput.NOTE in state.invalid,
            singleLine = false,
        )

        TextInput(
            draft.sourceUrl,
            { v -> viewModel.edit { it.copy(sourceUrl = v.trim()) } },
            R.string.restaurant_link,
            SharedLink.URL_MAX,
            modifier = focus.on(RestaurantInput.LINK),
            invalid = RestaurantInput.LINK in state.invalid,
            error = if (RestaurantError.INVALID_LINK in state.errors) R.string.restaurant_link_error else null,
        )
        if (draft.latitude != null && draft.longitude != null && state.location == LocationState.IDLE) {
            Hint(R.string.restaurant_position_known)
        }
    }
}

@Composable
private fun Hint(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NumberNote(proposal: NumberProposal, onAccept: () -> Unit, onRefuse: () -> Unit) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(
            stringResource(if (proposal.typed) R.string.number_typed else R.string.number_nearby, proposal.number),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onAccept) { Text(stringResource(R.string.number_add, proposal.number)) }
            TextButton(onClick = onRefuse) { Text(stringResource(R.string.number_refuse)) }
        }
    }
}

@Composable
private fun AlreadyThereNote(there: AlreadyThere, onOpen: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(
            stringResource(if (there.sure) R.string.restaurant_already_there else R.string.restaurant_maybe_there, there.name),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onOpen(there.id) }) { Text(stringResource(R.string.restaurant_already_open)) }
    }
}

@Composable
private fun AddressSearchDialog(
    search: AddressSearchState,
    onQuery: (String) -> Unit,
    onSearch: () -> Unit,
    onChoose: (Place) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (search.fromGoogle) R.string.google_add else R.string.address_search)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search.query,
                    onValueChange = onQuery,
                    singleLine = true,
                    label = { Text(stringResource(if (search.fromGoogle) R.string.google_add_hint else R.string.address_search_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    search.needsKey -> Text(stringResource(R.string.google_add_needs_key), color = MaterialTheme.colorScheme.error)
                    search.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    search.failed -> Text(stringResource(R.string.address_search_failed), color = MaterialTheme.colorScheme.error)
                    search.results?.isEmpty() == true -> Text(stringResource(R.string.address_search_none))
                }
                // Le texte exact n'a rien donné : on dit ce qui a été cherché à la place.
                if (!search.busy && !search.failed && search.searched.size > 1) {
                    Text(
                        stringResource(R.string.address_search_retried, search.searched.drop(1).joinToString("\n")),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(search.results.orEmpty()) { place ->
                        ListItem(
                            headlineContent = { Text(place.name.ifBlank { place.address }) },
                            supportingContent = { Text(place.label, maxLines = 2) },
                            modifier = Modifier.clickable { onChoose(place) },
                        )
                    }
                }
                if (search.fromGoogle && search.results == null) Hint(R.string.google_add_shortest)
                // Attribution demandée par OpenStreetMap.
                Text(stringResource(R.string.address_search_attribution), style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onSearch, enabled = !search.busy) {
                Text(stringResource(if (search.fromGoogle) R.string.google_add_go else R.string.address_search_go))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun TextInput(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    max: Int,
    modifier: Modifier = Modifier,
    invalid: Boolean = false,
    /** Pourquoi le champ est refusé, quand ce n'est pas sa longueur. */
    error: Int? = null,
    help: Int? = null,
    singleLine: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        // On laisse dépasser un peu pour que le collage ne soit pas tronqué en silence ; la validation tranche.
        onValueChange = { onChange(it.take(max + 20)) },
        label = { Text(stringResource(label)) },
        isError = invalid || error != null,
        supportingText = when {
            error != null -> ({ Text(stringResource(error)) })
            invalid -> ({ Text(stringResource(R.string.field_too_long, max)) })
            help != null -> ({ Text(stringResource(help)) })
            else -> null
        },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, keyboardType = keyboard),
        modifier = modifier.fillMaxWidth(),
    )
}
