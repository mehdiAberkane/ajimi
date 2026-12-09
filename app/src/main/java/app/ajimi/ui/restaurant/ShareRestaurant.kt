package app.ajimi.ui.restaurant

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import app.ajimi.R
import app.ajimi.domain.restaurant.RestaurantShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Couleurs de la carte partagée, prises du thème choisi. */
data class ShareColors(val background: Int, val surface: Int, val text: Int, val muted: Int, val accent: Int)

/** Envoie une fiche à un ami par n'importe quelle appli (messages, mail…) : rien ne passe par Ajimi. */
object ShareRestaurant {
    private const val DIR = "share"
    private const val WIDTH = 1080
    private const val MARGIN = 72f
    private const val PADDING = 56f

    fun text(context: Context, share: RestaurantShare): String = buildList {
        add(listOf(share.name, share.details).filter { it.isNotEmpty() }.joinToString(" — "))
        if (share.address.isNotEmpty()) add(share.address)
        share.score?.let { add(context.getString(R.string.share_score, it)) }
        if (share.dishes.isNotEmpty()) add(context.getString(R.string.share_dishes, share.dishes.joinToString(", ")))
        share.link?.let(::add)
    }.joinToString("\n")

    fun sendText(context: Context, share: RestaurantShare) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, share.name)
            .putExtra(Intent.EXTRA_TEXT, text(context, share))
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_chooser)))
    }

    /** L'image va avec le lien en texte : sur une image, il ne se clique pas. */
    suspend fun sendImage(context: Context, share: RestaurantShare, colors: ShareColors) {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, DIR).apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "ajimi-${System.currentTimeMillis()}.png")
            val bitmap = render(context, share, colors)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply {
                clipData = ClipData.newRawUri(share.name, uri)
                share.link?.let { putExtra(Intent.EXTRA_TEXT, "${share.name}\n$it") }
            }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_chooser)))
    }

    /** Une carte de visite du resto : nom, détails, adresse, note du carnet, plats à prendre. */
    fun render(context: Context, share: RestaurantShare, colors: ShareColors): Bitmap {
        val inner = (WIDTH - 2 * MARGIN - 2 * PADDING).toInt()
        fun paint(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        fun layout(text: String, paint: TextPaint) =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, inner).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()

        // Chaque bloc et l'espace à laisser au-dessus.
        val blocks = buildList {
            add(layout(share.name, paint(76f, colors.text, bold = true)) to 0f)
            if (share.details.isNotEmpty()) add(layout(share.details, paint(40f, colors.muted)) to 16f)
            if (share.address.isNotEmpty()) add(layout(share.address, paint(40f, colors.text)) to 28f)
            share.score?.let { add(layout(context.getString(R.string.share_score, it), paint(52f, colors.accent, bold = true)) to 44f) }
            if (share.dishes.isNotEmpty()) {
                add(layout(context.getString(R.string.share_dishes_title), paint(36f, colors.muted, bold = true)) to 44f)
                share.dishes.forEach { add(layout("•  $it", paint(44f, colors.text)) to 12f) }
            }
        }
        val footer = layout(context.getString(R.string.share_footer), paint(30f, colors.muted))
        val cardHeight = PADDING * 2 + blocks.sumOf { (l, gap) -> (l.height + gap).toDouble() }.toFloat()
        val height = (MARGIN * 2 + cardHeight + 24f + footer.height).toInt()

        val bitmap = createBitmap(WIDTH, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(colors.background)
        val card = RectF(MARGIN, MARGIN, WIDTH - MARGIN, MARGIN + cardHeight)
        canvas.drawRoundRect(card, 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.surface })
        canvas.drawRect(RectF(card.left, card.top + 48f, card.left + 12f, card.bottom - 48f), Paint().apply { color = colors.accent })

        var y = card.top + PADDING
        blocks.forEach { (l, gap) ->
            y += gap
            canvas.withTranslation(card.left + PADDING, y) { l.draw(this) }
            y += l.height
        }
        canvas.withTranslation(card.left + PADDING, card.bottom + 24f) { footer.draw(this) }
        return bitmap
    }
}
