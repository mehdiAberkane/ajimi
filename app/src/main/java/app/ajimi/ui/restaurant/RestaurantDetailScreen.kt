package app.ajimi.ui.restaurant

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.dish.RecommendedDish
import app.ajimi.domain.dish.TastedDish
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.restaurant.PhoneNumber
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.restaurant.RestaurantShare
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.domain.restaurant.Tags
import app.ajimi.domain.visit.Criterion
import app.ajimi.domain.visit.Money
import app.ajimi.ui.components.CameraCapture
import app.ajimi.ui.components.CriteriaAverages
import app.ajimi.ui.components.CriteriaScores
import app.ajimi.ui.components.PhotoThumbnail
import app.ajimi.ui.components.ScoreRow
import app.ajimi.ui.components.rememberPhoto
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle

@Composable
fun RestaurantDetailScreen(
    onEdit: (String) -> Unit,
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

    // La visite pour laquelle on a ouvert la galerie ou l'appareil photo, et le fichier de la prise de vue.
    var photoVisit by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    val onPhotoDone: (Boolean) -> Unit = { ok ->
        CameraCapture.clear(context)
        if (!ok) Toast.makeText(context, R.string.photo_unreadable, Toast.LENGTH_SHORT).show()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val visitId = photoVisit
        if (uri != null && visitId != null) viewModel.addPhoto(visitId, uri, onPhotoDone)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val visitId = photoVisit
        val uri = cameraUri
        if (taken && visitId != null && uri != null) viewModel.addPhoto(visitId, uri.toUri(), onPhotoDone) else CameraCapture.clear(context)
    }
    var visitToDelete by rememberSaveable { mutableStateOf<String?>(null) }
    var removingPhoto by rememberSaveable { mutableStateOf(false) }
    var sharing by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    val google by viewModel.google.collectAsStateWithLifecycle()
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
                RestaurantInfo(current.restaurant, current.average, current.criteria)
                GoogleInfoCard(google)
                if (current.recommended.isNotEmpty()) RecommendedSection(current.recommended)
                if (current.tastedDishes.isNotEmpty()) TastedDishesSection(current.tastedDishes)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onPlan(id) }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.outing_plan))
                    }
                    OutlinedButton(onClick = { sharing = true }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.share))
                    }
                }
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
                    // Les critères dépliés suivent leur visite, pas sa place dans la liste.
                    key(visit.visit.id) {
                        VisitCard(
                            visit,
                            onRate = { score -> viewModel.rate(visit.visit.id, score) },
                            onCriterion = { criterion, score -> viewModel.rate(visit.visit.id, criterion, score) },
                            onEdit = { onEditVisit(id, visit.visit.id) },
                            onDish = { dishId -> onDish(visit.visit.id, dishId) },
                            onGallery = {
                                photoVisit = visit.visit.id
                                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            onCamera = {
                                photoVisit = visit.visit.id
                                val uri = CameraCapture.newUri(context)
                                cameraUri = uri.toString()
                                camera.launch(uri)
                            },
                            onPhoto = { viewing = it },
                            onDelete = { visitToDelete = visit.visit.id },
                        )
                    }
                }
            }
        }
    }

    val loaded = state as? RestaurantDetailState.Loaded
    val viewed = viewing?.let { id -> loaded?.visits?.flatMap { it.photos }?.firstOrNull { it.id == id } }
    if (viewed != null) {
        PhotoViewer(
            sha256 = viewed.sha256,
            onDelete = { removingPhoto = true },
            onDismiss = { viewing = null },
        )
        if (removingPhoto) {
            ConfirmDialog(
                title = R.string.photo_remove_title,
                body = R.string.photo_remove_body,
                onConfirm = {
                    removingPhoto = false
                    viewing = null
                    viewModel.deletePhoto(viewed.id)
                },
                onDismiss = { removingPhoto = false },
            )
        }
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
private fun RestaurantInfo(restaurant: RestaurantEntity, average: Double?, criteria: Map<Criterion, Double>) {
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
        placeStatusLabel(restaurant.status)?.let {
            Text(stringResource(it), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        }
        CriteriaAverages(criteria)
        // En travaux, on peut encore appeler pour connaître la réouverture.
        if (restaurant.status != PlaceStatus.CLOSED) ContactButtons(restaurant)
        Field(R.string.restaurant_address, restaurant.address)
        Field(R.string.restaurant_district, restaurant.district)
        Field(R.string.restaurant_cuisine, restaurant.cuisine)
        Field(R.string.restaurant_price, restaurant.priceLevel?.let(::priceLabel).orEmpty())
        HoursField(restaurant.openingHours)
        Field(R.string.restaurant_phone, restaurant.phone)
        Field(R.string.restaurant_tags, Tags.format(restaurant.tags))
        Field(R.string.restaurant_recommended_by, restaurant.recommendedBy)
        Field(R.string.restaurant_note, restaurant.note)
        if (restaurant.sourceUrl.isNotEmpty() && SharedLink.isSafeUrl(restaurant.sourceUrl)) {
            val context = LocalContext.current
            val label = if (SharedLink.isGoogleMaps(restaurant.sourceUrl)) R.string.restaurant_link_maps else R.string.restaurant_link_open
            // Le lien n'est ouvert (et donc la page téléchargée) que sur demande. Son adresse se lit dans « Modifier ».
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, restaurant.sourceUrl.toUri())) }
                    .onFailure { Toast.makeText(context, R.string.restaurant_link_no_app, Toast.LENGTH_SHORT).show() }
            }) { Text(stringResource(label)) }
        }
    }
}

/** Appeler ou réserver en un geste. Une fiche reçue est contrôlée ici aussi, avant d'ouvrir quoi que ce soit. */
@Composable
private fun ContactButtons(restaurant: RestaurantEntity) {
    val context = LocalContext.current
    val number = PhoneNumber.dial(restaurant.phone)
    val booking = restaurant.bookingUrl.takeIf { it.isNotEmpty() && SharedLink.isSafeUrl(it) }
    if (number == null && booking == null) return
    fun open(intent: Intent, error: Int) {
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, error, Toast.LENGTH_SHORT).show() }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (number != null) {
            // ACTION_DIAL ouvre le clavier avec le numéro : c'est l'utilisateur qui lance l'appel.
            FilledTonalButton(
                onClick = { open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), R.string.restaurant_call_no_app) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.restaurant_call)) }
        }
        if (booking != null) {
            FilledTonalButton(
                onClick = { open(Intent(Intent.ACTION_VIEW, booking.toUri()), R.string.restaurant_link_no_app) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.restaurant_book)) }
        }
    }
}

@Composable
private fun VisitCard(
    visit: VisitUi,
    onRate: (Int?) -> Unit,
    onCriterion: (Criterion, Int?) -> Unit,
    onEdit: () -> Unit,
    onDish: (String?) -> Unit,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onPhoto: (String) -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val price = visit.visit.pricePaidCents?.let { " · ${Money.format(it)}" }.orEmpty()
                Text(
                    visitDay(visit.visit.dateEpochDay) + price,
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
            CriteriaAverages(visit.criteria)

            Text(stringResource(R.string.your_score), style = MaterialTheme.typography.labelMedium)
            ScoreRow(selected = visit.myScore, onSelect = onRate)
            CriteriaScores(mine = visit.myCriteria, onScore = onCriterion)

            if (visit.dishes.isNotEmpty()) {
                Text(stringResource(R.string.dishes), style = MaterialTheme.typography.labelMedium)
                visit.dishes.forEach { dish -> DishRow(dish, onClick = { onDish(dish.dish.id) }) }
            }

            if (visit.photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(visit.photos, key = { it.id }) { photo ->
                        PhotoThumbnail(photo.sha256, 88.dp, Modifier.clickable { onPhoto(photo.id) })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onGallery) { Text(stringResource(R.string.photo_gallery)) }
                TextButton(onClick = onCamera) { Text(stringResource(R.string.photo_camera)) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onDish(null) }) { Text(stringResource(R.string.dish_add)) }
                TextButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
        }
    }
}

/** Les horaires jour par jour et « ouvert / fermé maintenant » ; un texte non reconnu est montré tel quel. */
@Composable
private fun HoursField(raw: String) {
    if (raw.isBlank()) return
    val hours = OpeningHours.parse(raw)
    if (hours == null) {
        Field(R.string.restaurant_hours, raw)
        return
    }
    val open = hours.isOpen(LocalDateTime.now())
    Column {
        Text(stringResource(R.string.restaurant_hours), style = MaterialTheme.typography.labelLarge)
        Text(
            stringResource(if (open) R.string.restaurant_open_now else R.string.restaurant_closed_now),
            color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        val closed = stringResource(R.string.restaurant_closed_day)
        val locale = LocalConfiguration.current.locales[0]
        DayOfWeek.entries.forEach { day ->
            val ranges = hours.week[day].orEmpty()
            Row {
                Text(
                    day.getDisplayName(TextStyle.SHORT, locale),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(56.dp),
                )
                Text(
                    if (ranges.isEmpty()) closed else ranges.joinToString(", ") { it.format().replace("-", " – ") },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ranges.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                )
            }
        }
    }
}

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
            dish.average?.let {
                Text(stringResource(R.string.average_out_of_ten, Ranking.format(it)), color = MaterialTheme.colorScheme.primary)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** « Prends le… » : les plats que vous aimez, mis en avant en haut de la fiche. */
@Composable
private fun RecommendedSection(dishes: List<RecommendedDish>) {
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

/** Une photo en grand, avec de quoi la retirer de la visite. */
@Composable
private fun PhotoViewer(sha256: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val image = rememberPhoto(sha256, targetPx = 1600)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (image != null) {
                    Image(
                        image,
                        contentDescription = stringResource(R.string.photo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(stringResource(R.string.photo_pending), color = Color.White)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.photo_remove)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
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

/** Les plats à prendre sont ceux que le carnet recommande (« Prends le… »). */
private fun shareOf(state: RestaurantDetailState.Loaded): RestaurantShare {
    val r = state.restaurant
    return RestaurantShare.of(
        r.name, r.address, r.district, r.cuisine, r.priceLevel, r.sourceUrl, r.latitude, r.longitude, state.average,
        state.recommended.map { it.name },
    )
}
