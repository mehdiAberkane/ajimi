package app.ajimi.data.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import app.ajimi.domain.photo.PhotoSize
import app.ajimi.sync.Sha256
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class ImportedPhoto(val sha256: String, val width: Int, val height: Int)

/**
 * Fait de la photo choisie une copie légère : plus grand côté à 1600 px, en WebP.
 *
 * La photo est décodée puis réencodée : la copie ne garde aucune métadonnée EXIF (position GPS,
 * appareil, date…). L'orientation est appliquée aux pixels au décodage. L'original n'est pas touché.
 */
@Singleton
class PhotoImporter @Inject constructor(@param:ApplicationContext private val context: Context, private val files: LocalPhotoFiles) {
    /** @return `null` si l'image est illisible. */
    suspend fun import(uri: Uri): ImportedPhoto? = withContext(Dispatchers.IO) {
        val bitmap = decodePhoto(context, uri, PhotoSize.MAX_SIDE) ?: return@withContext null
        try {
            val bytes = ByteArrayOutputStream().use { out ->
                @Suppress("DEPRECATION")
                val format = if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.R
                ) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                check(bitmap.compress(format, PhotoSize.WEBP_QUALITY, out)) { "Compression impossible" }
                out.toByteArray()
            }
            val sha = Sha256.of(bytes)
            files.write(sha, bytes)
            ImportedPhoto(sha, bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }
}

/** Décode une image choisie, réduite à [maxSide] et remise à l'endroit ; `null` si elle est illisible. */
internal fun decodePhoto(context: Context, uri: Uri, maxSide: Int): Bitmap? = try {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val target = PhotoSize.fit(info.size.width, info.size.height, maxSide)
        decoder.setTargetSize(target.width, target.height)
        // Un bitmap logiciel, pour pouvoir lire ses pixels.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}
