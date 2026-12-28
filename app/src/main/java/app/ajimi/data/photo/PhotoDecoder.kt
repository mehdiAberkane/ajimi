package app.ajimi.data.photo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.ajimi.domain.photo.PhotoSize

private const val MAX_DECODE_SIDE = 4 * PhotoSize.MAX_SIDE

/** La photo réduite, d'au moins [targetPx] de côté si elle les a ; `null` si elle est absente ou illisible. */
fun LocalPhotoFiles.decode(sha256: String, targetPx: Int): Bitmap? {
    if (!exists(sha256)) return null
    val path = file(sha256).path
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) {
        discardIfDamaged(sha256)
        return null
    }
    // Une photo reçue par la synchro peut avoir été déposée par n'importe qui dans le dossier :
    // on refuse les dimensions qui n'ont rien à voir avec nos copies de 1600 px.
    if (bounds.outWidth !in 1..MAX_DECODE_SIDE || bounds.outHeight !in 1..MAX_DECODE_SIDE) return null
    val options = BitmapFactory.Options().apply { inSampleSize = PhotoSize.sampleSize(bounds.outWidth, bounds.outHeight, targetPx) }
    return BitmapFactory.decodeFile(path, options) ?: null.also { discardIfDamaged(sha256) }
}
