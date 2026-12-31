package app.ajimi.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.ajimi.domain.map.PinKind

/*
 * Une forme par catégorie, en plus de la couleur (AJI-134) : rond « à tester », pouce levé « testé » (AJI-177), cœur
 * « aimé ». Elles se distinguent ainsi en niveaux de gris. Les mêmes tracés servent à la carte et à sa légende.
 */

internal val PinKind.color: Color
    get() = when (this) {
        PinKind.TO_TRY -> Color(0xFF2E9E4F)
        PinKind.TRIED -> Color(0xFF5B7DB1)
        PinKind.LOVED -> Color(0xFFB7472A)
    }

/** La forme de l'épingle, centrée en ([center], [center]), dans un cercle de rayon [radius]. */
internal fun pinPath(kind: PinKind, center: Float, radius: Float): Path = Path().apply {
    fun x(value: Float) = center + value * radius
    when (kind) {
        PinKind.TO_TRY -> addCircle(center, center, radius * 0.9f, Path.Direction.CW)
        PinKind.TRIED -> {
            moveTo(x(-0.95f), x(-0.05f))
            lineTo(x(-0.5f), x(-0.05f))
            lineTo(x(-0.05f), x(-0.85f))
            quadTo(x(0.05f), x(-1.05f), x(0.25f), x(-0.95f))
            quadTo(x(0.42f), x(-0.85f), x(0.36f), x(-0.62f))
            lineTo(x(0.22f), x(-0.2f))
            lineTo(x(0.75f), x(-0.2f))
            quadTo(x(1.02f), x(-0.2f), x(0.97f), x(0.08f))
            lineTo(x(0.8f), x(0.68f))
            quadTo(x(0.72f), x(0.9f), x(0.5f), x(0.9f))
            lineTo(x(-0.95f), x(0.9f))
            close()
        }
        PinKind.LOVED -> {
            moveTo(x(0f), x(1f))
            cubicTo(x(-1.5f), x(0f), x(-1.15f), x(-1.05f), x(-0.5f), x(-0.95f))
            cubicTo(x(-0.2f), x(-0.9f), x(-0.05f), x(-0.65f), x(0f), x(-0.45f))
            cubicTo(x(0.05f), x(-0.65f), x(0.2f), x(-0.9f), x(0.5f), x(-0.95f))
            cubicTo(x(1.15f), x(-1.05f), x(1.5f), x(0f), x(0f), x(1f))
            close()
        }
    }
}

/** Le nom de l'image d'une épingle dans le style de la carte. */
internal fun pinImage(kind: PinKind, approximate: Boolean): String = "ajimi-${kind.name}-${if (approximate) "vide" else "plein"}"

/** Une épingle pleine, bordée de blanc ; placée grâce au lien Google Maps, seulement son contour (AJI-109). */
internal fun pinBitmap(context: Context, kind: PinKind, approximate: Boolean): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (PIN_DP * metrics.density).toInt()
    val bitmap = Bitmap.createBitmap(metrics, size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val path = pinPath(kind, size / 2f, RADIUS_DP * metrics.density)
    val white = Color.White.toArgb()
    val own = kind.color.toArgb()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    fun stroke(color: Int, dp: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = dp * metrics.density
        canvas.drawPath(path, paint)
    }
    stroke(white, 4f)
    paint.style = Paint.Style.FILL
    paint.color = if (approximate) white else own
    canvas.drawPath(path, paint)
    if (approximate) stroke(own, 2.5f)
    return bitmap
}

private const val PIN_DP = 26
private const val RADIUS_DP = 9.5f
