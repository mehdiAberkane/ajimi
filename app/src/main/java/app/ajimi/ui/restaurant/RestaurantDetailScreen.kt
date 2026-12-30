package app.ajimi.ui.restaurant

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.photo.PhotoKind
import app.ajimi.domain.restaurant.RestaurantShare
import app.ajimi.ui.components.CameraCapture
import app.ajimi.ui.lists.RestaurantThemeLists
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun RestaurantDetailScreen(
    onAddVisit: (String) -> Unit,
    onEditVisit: (restaurantId: String, visitId: String) -> Unit,
    onDish: (visitId: String, dishId: String?) -> Unit,
    onPlan: (restaurantId: String) -> Unit,
    onGone: () -> Unit,
    viewModel: RestaurantDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }

    // La visite pour laquelle on a ouvert la galerie ou l'appareil photo (aucune : la fiche), et le fichier de la prise de vue.
    var photoVisit by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    var photoKind by rememberSaveable { mutableStateOf(PhotoKind.PLACE) }
    var addingPhoto by rememberSaveable { mutableStateOf(false) }
    val onPhotoDone: (Boolean) -> Unit = { ok ->
        CameraCapture.clear(context)
        if (!ok) Toast.makeText(context, R.string.photo_unreadable, Toast.LENGTH_SHORT).show()
    }
    val addPhoto: (Uri) -> Unit = { uri ->
        val visitId = photoVisit
        if (visitId != null) viewModel.addPhoto(visitId, uri, onPhotoDone) else viewModel.addPlacePhoto(photoKind, uri, onPhotoDone)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) addPhoto(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = cameraUri
        if (taken && uri != null) addPhoto(uri.toUri()) else CameraCapture.clear(context)
    }
    val openGallery: (String?) -> Unit = { visitId ->
        photoVisit = visitId
        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val openCamera: (String?) -> Unit = { visitId ->
        photoVisit = visitId
        val uri = CameraCapture.newUri(context)
        cameraUri = uri.toString()
        camera.launch(uri)
    }
    var visitToDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    val google by viewModel.google.collectAsStateWithLifecycle()
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    val placePhotos by viewModel.placePhotos.collectAsStateWithLifecycle()
    val wishes by viewModel.wishes.collectAsStateWithLifecycle()
    when (val current = state) {
        RestaurantDetailState.Loading -> Unit
        RestaurantDetailState.Gone -> LaunchedEffect(Unit) { onGone() }
        is RestaurantDetailState.Loaded -> {
            val id = current.restaurant.id
            // Liste paresseuse : seules les visites à l'écran sont composées, même sur une fiche de 100 visites.
            val list = rememberLazyListState()
            var opened by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                val visit = current.visits.indexOfFirst { it.visit.id == viewModel.openOn }
                if (opened || visit < 0) return@LaunchedEffect
                // Les visites ferment la liste, juste avant « Supprimer » : on compte depuis la fin.
                val count = snapshotFlow { list.layoutInfo.totalItemsCount }.first { it > current.visits.size }
                list.scrollToItem(count - 1 - current.visits.size + visit)
                opened = true
            }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "info") { RestaurantInfo(current.restaurant, current.average, current.criteria) }
                item(key = "lists") { RestaurantThemeLists(lists.all, lists.mine, viewModel::setLists, viewModel::createList) }
                if (placePhotos.isNotEmpty()) item(key = "photos") { PlacePhotos(placePhotos, onPhoto = { viewing = it }) }
                item(key = "google") { GoogleInfoCard(google) }
                if (current.recommended.isNotEmpty()) item(key = "recommended") { RecommendedSection(current.recommended) }
                if (current.tastedDishes.isNotEmpty()) item(key = "tasted") { TastedDishesSection(current.tastedDishes) }
                item(key = "wishes") { DishWishesSection(wishes, viewModel::addWish, viewModel::removeWish) }
                item(key = "actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onPlan(id) }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.outing_plan))
                            }
                            OutlinedButton(onClick = { sharing = true }, modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.share))
                            }
                        }
                        OutlinedButton(onClick = { addingPhoto = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.place_photo_add))
                        }
                        HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.visits),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { onAddVisit(id) }) { Text(stringResource(R.string.visit_add)) }
                        }
                        if (current.visits.isEmpty()) {
                            Text(stringResource(R.string.visits_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                // Une clé par visite : les critères dépliés suivent leur visite, pas sa place dans la liste.
                items(current.visits, key = { it.visit.id }) { visit ->
                    VisitCard(
                        visit,
                        onRate = { score -> viewModel.rate(visit.visit.id, score) },
                        onCriterion = { criterion, score -> viewModel.rate(visit.visit.id, criterion, score) },
                        onEdit = { onEditVisit(id, visit.visit.id) },
                        onDish = { dishId -> onDish(visit.visit.id, dishId) },
                        onGallery = { openGallery(visit.visit.id) },
                        onCamera = { openCamera(visit.visit.id) },
                        onPhoto = { viewing = it },
                        onDelete = { visitToDelete = visit.visit.id },
                    )
                }
                // Tout en bas, à l'écart des autres actions.
                item(key = "delete") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HorizontalDivider()
                        TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.restaurant_delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    val loaded = state as? RestaurantDetailState.Loaded
    // Les photos de la même visite, ou celles de la fiche : on passe de l'une à l'autre du doigt.
    val album = (loaded?.visits.orEmpty().map { it.photos } + listOf(placePhotos)).firstOrNull { of -> of.any { it.id == viewing } }
    var removed by rememberSaveable { mutableStateOf<String?>(null) }
    viewing?.takeIf { album != null }?.let { first ->
        PhotoViewer(
            album.orEmpty().map { ViewedPhoto(it.id, it.sha256) },
            first = first,
            title = null,
            actionLabel = stringResource(R.string.photo_remove),
            onAction = { removed = it },
            onDismiss = { viewing = null },
        )
        removed?.let { photoId ->
            ConfirmDialog(
                title = R.string.photo_remove_title,
                body = R.string.photo_remove_body,
                onConfirm = {
                    removed = null
                    viewing = null
                    viewModel.deletePhoto(photoId)
                },
                onDismiss = { removed = null },
            )
        }
    }

    if (addingPhoto) {
        AddPlacePhotoDialog(
            photoKind,
            onKind = { photoKind = it },
            onGallery = {
                addingPhoto = false
                openGallery(null)
            },
            onCamera = {
                addingPhoto = false
                openCamera(null)
            },
            onDismiss = { addingPhoto = false },
        )
    }

    if (sharing && loaded != null) {
        val share = shareOf(loaded)
        AlertDialog(
            onDismissRequest = { sharing = false },
            title = { Text(stringResource(R.string.share_title)) },
            text = { Text(stringResource(R.string.share_explain)) },
            confirmButton = {
                TextButton(onClick = {
                    sharing = false
                    val shareColors = ShareColors(
                        colors.background.toArgb(),
                        colors.surfaceContainer.toArgb(),
                        colors.onSurface.toArgb(),
                        colors.onSurfaceVariant.toArgb(),
                        colors.primary.toArgb(),
                    )
                    scope.launch { ShareRestaurant.sendImage(context, share, shareColors) }
                }) { Text(stringResource(R.string.share_as_image)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    sharing = false
                    ShareRestaurant.sendText(context, share)
                }) { Text(stringResource(R.string.share_as_text)) }
            },
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = R.string.restaurant_delete_title,
            body = R.string.restaurant_delete_body,
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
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
internal fun ConfirmDialog(title: Int, body: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Les plats à prendre sont ceux que le carnet recommande (« Prends le… »). */
private fun shareOf(state: RestaurantDetailState.Loaded): RestaurantShare {
    val r = state.restaurant
    return RestaurantShare.of(
        r.name, r.address, r.district, r.cuisine, r.priceLevel, r.sourceUrl, r.latitude, r.longitude, state.average,
        state.recommended.map { it.name },
    )
}
