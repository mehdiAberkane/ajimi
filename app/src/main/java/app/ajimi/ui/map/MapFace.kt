package app.ajimi.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import app.ajimi.R

/** Ce qui marque sa propre position sur la carte (AJI-178), au choix de chacun sur son téléphone. */
enum class MapFace(@param:StringRes val label: Int) {
    NEUTRAL(R.string.face_neutral),
    BEARD(R.string.face_beard),
    MAN(R.string.face_man),
    WOMAN(R.string.face_woman),
    DOT(R.string.face_dot),
    ;

    companion object {
        val DEFAULT = NEUTRAL

        /** Le choix enregistré ; celui par défaut s'il est absent ou inconnu. */
        fun of(name: String?): MapFace = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

@Composable
internal fun MapFaceIcon(face: MapFace, size: Dp) {
    Canvas(Modifier.size(size)) { drawIntoCanvas { drawFace(it.nativeCanvas, face, this.size.width) } }
}

internal fun faceBitmap(context: Context, face: MapFace): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (FACE_DP * metrics.density).toInt()
    return Bitmap.createBitmap(metrics, size, size, Bitmap.Config.ARGB_8888).also { drawFace(Canvas(it), face, size.toFloat()) }
}

/** Le même dessin pour la carte, sa légende et le réglage, dans un carré de [size] pixels de côté. */
internal fun drawFace(canvas: Canvas, face: MapFace, size: Float) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.save()
    // Le reste se dessine dans un cercle de rayon 1, centré en 0.
    canvas.translate(size / 2, size / 2)
    canvas.scale(size / 2, size / 2)
    fun disc(radius: Float, color: Int) = canvas.drawCircle(0f, 0f, radius, paint.apply { this.color = color })
    // Un trait sombre puis un blanc : le rond se détache d'une carte claire comme d'une sombre.
    disc(1f, INK)
    disc(0.92f, WHITE)
    if (face == MapFace.DOT) {
        disc(0.6f, INK)
    } else {
        disc(0.8f, SKY)
        canvas.clipPath(Path().apply { addCircle(0f, 0f, 0.8f, Path.Direction.CW) })
        drawHead(canvas, face, paint)
    }
    canvas.restore()
}

private fun drawHead(canvas: Canvas, face: MapFace, paint: Paint) {
    val head = RectF(-0.5f, -0.54f, 0.5f, 0.66f)
    val around = RectF(-0.56f, -0.64f, 0.56f, 0.74f)

    /** Les cheveux ou la barbe : le tour de la tête, entre deux hauteurs. */
    fun hair(top: Float, bottom: Float) {
        canvas.save()
        canvas.clipRect(-1f, top, 1f, bottom)
        canvas.drawOval(around, paint.apply { color = HAIR })
        canvas.restore()
    }
    if (face == MapFace.WOMAN) canvas.drawRoundRect(RectF(-0.68f, -0.68f, 0.68f, 0.9f), 0.6f, 0.6f, paint.apply { color = HAIR })
    canvas.drawOval(head, paint.apply { color = SKIN })
    if (face != MapFace.NEUTRAL) hair(-1f, -0.2f)
    if (face == MapFace.BEARD) hair(0.18f, 1f)
    for (side in listOf(-0.2f, 0.2f)) canvas.drawCircle(side, 0f, 0.075f, paint.apply { color = INK })
    val smile = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.08f
        color = if (face == MapFace.BEARD) WHITE else INK
    }
    canvas.drawArc(RectF(-0.22f, 0.08f, 0.22f, 0.42f), 25f, 130f, false, smile)
}

private const val FACE_DP = 38
private const val INK = 0xFF1B1B1F.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val SKY = 0xFFA9D8F0.toInt()
private const val SKIN = 0xFFFFD166.toInt()
private const val HAIR = 0xFF5A3825.toInt()
