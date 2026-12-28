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
import app.ajimi.ui.components.AppLanguage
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
        share.score?.let { add(context.getString(R.string.share_score, AppLanguage.decimal(it))) }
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
        sendPng(context, share.name, share.link?.let { "${share.name}\n$it" }) { render(context, share, colors) }
    }

    /** Écrit l'image dans le cache partagé (en effaçant la précédente) et l'envoie par n'importe quelle appli. */
    suspend fun sendPng(context: Context, title: String, text: String?, render: () -> Bitmap) {
        val uri = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, DIR).apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "ajimi-${System.currentTimeMillis()}.png")
            val bitmap = render()
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply {
                clipData = ClipData.newRawUri(title, uri)
                text?.let { putExtra(Intent.EXTRA_TEXT, it) }
            }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_chooser)))
    }

    /** Une carte de visite du resto : nom, détails, adresse, note du carnet, plats à prendre. */
    fun render(context: Context, share: RestaurantShare, colors: ShareColors): Bitmap = card(context, colors) {
        add(Line(share.name, 76f, colors.text, bold = true))
        if (share.details.isNotEmpty()) add(Line(share.details, 40f, colors.muted, gap = 16f))
        if (share.address.isNotEmpty()) add(Line(share.address, 40f, colors.text, gap = 28f))
        share.score?.let {
            add(Line(context.getString(R.string.share_score, AppLanguage.decimal(it)), 52f, colors.accent, bold = true, gap = 44f))
        }
        if (share.dishes.isNotEmpty()) {
            add(Line(context.getString(R.string.share_dishes_title), 36f, colors.muted, bold = true, gap = 44f))
            share.dishes.forEach { add(Line("•  $it", 44f, colors.text, gap = 12f)) }
        }
    }

    /** Une ligne de la carte : texte, taille, couleur, et l'espace à laisser au-dessus. */
    data class Line(val text: String, val size: Float, val color: Int, val bold: Boolean = false, val gap: Float = 0f)

    /** Une carte arrondie sur le fond du thème, une ligne d'accent à gauche, le pied « Ajimi » dessous. */
    fun card(context: Context, colors: ShareColors, lines: MutableList<Line>.() -> Unit): Bitmap {
        val inner = (WIDTH - 2 * MARGIN - 2 * PADDING).toInt()
        fun layout(line: Line): StaticLayout {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = line.size
                color = line.color
                typeface = Typeface.create(Typeface.DEFAULT, if (line.bold) Typeface.BOLD else Typeface.NORMAL)
            }
            return StaticLayout.Builder.obtain(line.text, 0, line.text.length, paint, inner)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        }

        val blocks = buildList(lines).map { layout(it) to it.gap }
        val footer = layout(Line(context.getString(R.string.share_footer), 30f, colors.muted))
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
