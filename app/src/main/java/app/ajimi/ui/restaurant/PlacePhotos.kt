package app.ajimi.ui.restaurant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.data.local.PhotoEntity
import app.ajimi.domain.photo.PhotoKind
import app.ajimi.ui.components.PhotoThumbnail

internal fun kindLabel(kind: PhotoKind): Int = when (kind) {
    PhotoKind.PLACE -> R.string.photo_kind_place
    PhotoKind.MENU -> R.string.photo_kind_menu
    PhotoKind.DISH -> R.string.photo_kind_dish
}

/** Les photos de la fiche (AJI-160), sans visite : la devanture ou la carte d'un resto « à tester ». */
@Composable
internal fun PlacePhotos(photos: List<PhotoEntity>, onPhoto: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, key = { it.id }) { photo ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PhotoThumbnail(photo.sha256, 88.dp, Modifier.clickable { onPhoto(photo.id) })
                PhotoKind.of(photo.kind)?.let {
                    Text(
                        stringResource(kindLabel(it)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Ce que la photo montre, puis d'où elle vient. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddPlacePhotoDialog(
    kind: PhotoKind,
    onKind: (PhotoKind) -> Unit,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.place_photo_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhotoKind.entries.forEach {
                        FilterChip(selected = it == kind, onClick = { onKind(it) }, label = { Text(stringResource(kindLabel(it))) })
                    }
                }
                Text(stringResource(R.string.place_photo_help), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onCamera) { Text(stringResource(R.string.photo_camera)) } },
        dismissButton = { TextButton(onClick = onGallery) { Text(stringResource(R.string.place_photo_gallery)) } },
    )
}
