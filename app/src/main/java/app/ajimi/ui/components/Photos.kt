package app.ajimi.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.ajimi.R
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.domain.photo.PhotoSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private const val MAX_DECODE_SIDE = 4 * PhotoSize.MAX_SIDE

/** Taille de vignette au-delà de laquelle une image n'est pas gardée en mémoire (la visionneuse, en 1600 px). */
private const val THUMBNAIL_MAX_PX = 256

/**
 * Les vignettes déjà décodées, par empreinte : une photo du carnet ne change jamais de contenu, la clé suffit.
 * Évite de relire et redécoder les fichiers à chaque retour sur la fiche ou au défilement des visites.
 */
internal object ThumbnailCache {
    private const val MAX_BYTES = 16 * 1024 * 1024

    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun key(sha256: String, targetPx: Int) = "$sha256@$targetPx"

    operator fun get(key: String): ImageBitmap? = cache.get(key)

    operator fun set(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

/** Charge une photo du carnet, sous-échantillonnée pour [targetPx] ; `null` si elle n'est pas (encore) là. */
@Composable
fun rememberPhoto(sha256: String, targetPx: Int): ImageBitmap? {
    val context = LocalContext.current
    val cacheable = targetPx <= THUMBNAIL_MAX_PX
    val key = ThumbnailCache.key(sha256, targetPx)
    val cached = if (cacheable) ThumbnailCache[key] else null
    val bitmap by produceState(cached, sha256, targetPx) {
        // Relu ici, pas seulement à la première composition : la même vignette peut changer de photo.
        val hit = if (cacheable) ThumbnailCache[key] else null
        if (hit != null) {
            value = hit
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) { loadPhoto(context, sha256, targetPx)?.asImageBitmap() }
        // Une photo absente n'est pas retenue : elle peut arriver par la synchro.
        if (loaded != null && cacheable) ThumbnailCache[key] = loaded
        value = loaded
    }
    return bitmap
}

private fun loadPhoto(context: Context, sha256: String, targetPx: Int): Bitmap? {
    val files = LocalPhotoFiles.of(context)
    if (!files.exists(sha256)) return null
    val path = files.file(sha256).path
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    // Une photo reçue par la synchro peut avoir été déposée par n'importe qui dans le dossier :
    // on refuse les dimensions qui n'ont rien à voir avec nos copies de 1600 px.
    if (bounds.outWidth !in 1..MAX_DECODE_SIDE || bounds.outHeight !in 1..MAX_DECODE_SIDE) return null
    val options = BitmapFactory.Options().apply { inSampleSize = PhotoSize.sampleSize(bounds.outWidth, bounds.outHeight, targetPx) }
    return BitmapFactory.decodeFile(path, options)
}

/** Une vignette carrée ; un nuage tant que la photo d'un autre membre n'est pas arrivée. */
@Composable
fun PhotoThumbnail(sha256: String, size: Dp, modifier: Modifier = Modifier) {
    val image = rememberPhoto(sha256, targetPx = THUMBNAIL_MAX_PX)
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                image,
                contentDescription = stringResource(R.string.photo),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
        } else {
            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.photo_pending))
        }
    }
}

/** L'appareil photo écrit dans un fichier temporaire du cache, partagé par FileProvider, sans permission. */
object CameraCapture {
    private const val DIR = "camera"

    fun newUri(context: Context): Uri {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        val file = File(dir, "${UUID.randomUUID()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
    }

    /** Efface les prises de vue temporaires : la copie compressée est dans le carnet. */
    fun clear(context: Context) {
        File(context.cacheDir, DIR).listFiles()?.forEach { it.delete() }
    }
}
