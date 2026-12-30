package app.ajimi.ui.restaurant

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.ajimi.R
import app.ajimi.ui.components.rememberPhoto

private const val MAX_ZOOM = 5f
private const val TAP_ZOOM = 2.5f

/** Une photo à voir en grand. */
internal data class ViewedPhoto(val id: String, val sha256: String)

/** Le décalage qui garde l'image agrandie dans l'écran : jamais plus loin que son bord. */
internal fun keptInside(offset: Offset, zoom: Float, size: IntSize): Offset {
    val x = size.width * (zoom - 1) / 2
    val y = size.height * (zoom - 1) / 2
    return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
}

/**
 * Des photos en grand (AJI-159) : on passe de l'une à l'autre du doigt, on agrandit en écartant deux doigts ou d'un double appui.
 * @param action le bouton de gauche, avec l'id de la photo à l'écran.
 */
@Composable
internal fun PhotoViewer(
    photos: List<ViewedPhoto>,
    first: String,
    title: String?,
    actionLabel: String,
    onAction: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val pager = rememberPagerState(photos.indexOfFirst { it.id == first }.coerceAtLeast(0)) { photos.size }
    var zoomed by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val position = if (photos.size > 1) stringResource(R.string.photo_position, pager.currentPage + 1, photos.size) else null
            listOfNotNull(title, position).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(" · "), color = Color.White) }
            HorizontalPager(
                pager,
                Modifier.weight(1f).fillMaxWidth(),
                key = { photos.getOrNull(it)?.id ?: it },
                // Agrandie, la photo se déplace sous le doigt au lieu de laisser la place à la suivante.
                userScrollEnabled = !zoomed,
            ) { page ->
                photos.getOrNull(page)?.let { photo ->
                    ZoomablePhoto(photo.sha256, shown = page == pager.currentPage, onZoomed = { zoomed = it })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { photos.getOrNull(pager.currentPage)?.let { onAction(it.id) } }) { Text(actionLabel) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            }
        }
    }
}

@Composable
private fun ZoomablePhoto(sha256: String, shown: Boolean, onZoomed: (Boolean) -> Unit) {
    val image = rememberPhoto(sha256, targetPx = 1600)
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    fun apply(newZoom: Float, newOffset: Offset, size: IntSize) {
        zoom = newZoom.coerceIn(1f, MAX_ZOOM)
        offset = keptInside(newOffset, zoom, size)
        onZoomed(zoom > 1f)
    }
    // Quittée, la photo reprend sa taille.
    LaunchedEffect(shown) {
        if (!shown) {
            zoom = 1f
            offset = Offset.Zero
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { at ->
                    val center = Offset(size.width / 2f, size.height / 2f)
                    if (zoom > 1f) apply(1f, Offset.Zero, size) else apply(TAP_ZOOM, (center - at) * (TAP_ZOOM - 1), size)
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // À un doigt sur une photo entière, le geste est laissé au passage à la suivante.
                        if (event.changes.count { it.pressed } > 1 || zoom > 1f) {
                            apply(zoom * event.calculateZoom(), offset + event.calculatePan(), size)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                image,
                contentDescription = stringResource(R.string.photo),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = offset.x
                    translationY = offset.y
                },
            )
        } else {
            Text(stringResource(R.string.photo_pending), color = Color.White)
        }
    }
}
