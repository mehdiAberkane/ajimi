package app.ajimi.data.receipt

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.ajimi.data.photo.decodePhoto
import app.ajimi.domain.receipt.Receipt
import app.ajimi.domain.receipt.ReceiptReading
import app.ajimi.domain.receipt.ReceiptText
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Lit un ticket de caisse sur le téléphone (modèle ML Kit embarqué). Ni la photo ni le texte lu ne sont gardés.
 * Les mesures d'usage que ML Kit envoie d'habitude à Google sont coupées dans le manifeste.
 */
@Singleton
class ReceiptReader @Inject constructor(@param:ApplicationContext private val context: Context) {

    /** @return `null` si l'image est illisible. */
    suspend fun read(uri: Uri): ReceiptReading? = withContext(Dispatchers.IO) {
        val bitmap = decodePhoto(context, uri, MAX_SIDE) ?: return@withContext null
        try {
            recognize(bitmap)?.let { text -> Receipt.read(text.textBlocks.flatMap { it.lines }.mapNotNull(::piece)) }
        } finally {
            bitmap.recycle()
        }
    }

    // Pas d'annulation en route : le bitmap ne doit pas être recyclé pendant que ML Kit le lit.
    private suspend fun recognize(bitmap: Bitmap): Text? = withContext(NonCancellable) {
        initialized
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { client ->
            suspendCancellableCoroutine { next ->
                client.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                    next.resume(if (task.isSuccessful) task.result else null)
                }
            }
        }
    }

    /** ML Kit ne démarre qu'au premier ticket lu, pas à l'ouverture de l'app. */
    private val initialized by lazy { MlKit.initialize(context) }

    private fun piece(line: Text.Line): ReceiptText? {
        val corners = line.cornerPoints?.takeIf { it.size == 4 } ?: return null
        val height = Math.hypot((corners[3].x - corners[0].x).toDouble(), (corners[3].y - corners[0].y).toDouble())
        return ReceiptText(
            text = line.text,
            x = corners.sumOf { it.x } / 4f,
            y = corners.sumOf { it.y } / 4f,
            height = height.toFloat(),
            angle = line.angle,
        )
    }

    private companion object {
        /** Assez pour les petits caractères d'un long ticket. */
        const val MAX_SIDE = 2400
    }
}
