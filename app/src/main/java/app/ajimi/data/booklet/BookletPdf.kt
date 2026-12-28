package app.ajimi.data.booklet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.scale
import androidx.core.graphics.withTranslation
import app.ajimi.R
import app.ajimi.domain.booklet.Booklet
import app.ajimi.domain.booklet.BookletPlace
import app.ajimi.domain.booklet.BookletVisit
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.visit.VisitDate
import app.ajimi.ui.restaurant.formatDay
import java.io.Closeable
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/** Les pages d'un livret, l'une après l'autre. */
internal interface Paper : Closeable {
    fun startPage(width: Int, height: Int, number: Int): Canvas

    fun endPage()

    fun writeTo(output: OutputStream)
}

internal class PdfPaper : Paper {
    private val pdf = PdfDocument()
    private var page: PdfDocument.Page? = null

    override fun startPage(width: Int, height: Int, number: Int): Canvas =
        pdf.startPage(PdfDocument.PageInfo.Builder(width, height, number).create()).also { page = it }.canvas

    override fun endPage() {
        page?.let(pdf::finishPage)
        page = null
    }

    override fun writeTo(output: OutputStream) = pdf.writeTo(output)

    override fun close() {
        endPage()
        pdf.close()
    }
}

/**
 * Dessine un livret sur des pages A4, de haut en bas (AJI-165). Les couleurs sont fixes : il est fait pour être imprimé ou
 * lu ailleurs, pas pour suivre le thème du téléphone.
 *
 * @param photo la photo d'une empreinte, d'au plus [PHOTO_PX] de côté, ou `null` si elle est illisible.
 */
internal class BookletPdf(private val context: Context, private val paper: Paper, private val photo: (String) -> Bitmap?) {
    private var page: Canvas? = null
    private var pages = 0
    private var y = 0f
    private val canvas: Canvas get() = checkNotNull(page)

    /** @param onPlace appelé avant chaque resto : l'appelant y montre l'avancée, et peut arrêter en levant une exception. */
    fun write(booklet: Booklet, output: OutputStream, onPlace: (Int) -> Unit) {
        newPage()
        text(booklet.title, 28f, ACCENT, bold = true)
        text(summary(booklet), 12f, MUTED, gap = 4f)
        booklet.places.forEachIndexed { index, place ->
            onPlace(index)
            draw(place)
        }
        endPage()
        paper.writeTo(output)
    }

    private fun summary(booklet: Booklet): String {
        val res = context.resources
        val visits = res.getQuantityString(R.plurals.visit_count, booklet.visits, booklet.visits)
        return res.getQuantityString(R.plurals.lists_count, booklet.places.size, booklet.places.size) + " · " + visits
    }

    private fun draw(place: BookletPlace) {
        val head = listOfNotNull(
            line(place.name, 17f, TEXT, bold = true),
            place.average?.let { line(context.getString(R.string.average_out_of_ten, Ranking.format(it)), 12f, ACCENT, bold = true) },
            place.details.takeIf { it.isNotEmpty() }?.let { line(it, 11f, MUTED) },
            place.address.takeIf { it.isNotEmpty() }?.let { line(it, 11f, MUTED) },
        )
        // Le nom ne reste pas seul en bas d'une page, loin de sa première visite.
        val firstVisit = if (place.visits.isEmpty()) 0f else VISIT_ROOM
        val height = head.sumOf { it.height }.toFloat()
        if (y + PLACE_GAP + height + firstVisit > BOTTOM) newPage() else y += PLACE_GAP
        canvas.drawRect(MARGIN, y - PLACE_GAP / 2, WIDTH - MARGIN, y - PLACE_GAP / 2 + 0.5f, Paint().apply { color = RULE })
        head.forEach { put(it, 0f) }
        place.visits.forEach(::draw)
    }

    private fun draw(visit: BookletVisit) {
        val day = if (VisitDate.isKnown(visit.epochDay)) formatDay(visit.epochDay) else context.getString(R.string.visit_date_unknown)
        val scores = visit.scores.joinToString(", ") { (name, score) -> context.getString(R.string.score_member, name, score) }
        text(listOf(day, scores).filter { it.isNotEmpty() }.joinToString("  ·  "), 11f, TEXT, bold = true, gap = 8f)
        visit.dishes.filter { it.name.isNotBlank() }.forEach { dish ->
            text("•  " + dish.name + dish.average?.let { "  ·  " + Ranking.format(it) }.orEmpty(), 11f, TEXT, gap = 2f)
        }
        visit.photos.chunked(PHOTOS_ACROSS).forEach { row -> photos(row.mapNotNull(photo)) }
    }

    private fun photos(row: List<Bitmap>) {
        if (row.isEmpty()) return
        val cell = (WIDTH - 2 * MARGIN - PHOTO_GAP * (PHOTOS_ACROSS - 1)) / PHOTOS_ACROSS
        val sizes = row.map { bitmap ->
            val ratio = min(cell / bitmap.width, PHOTO_HEIGHT / bitmap.height)
            bitmap.width * ratio to bitmap.height * ratio
        }
        val height = sizes.maxOf { it.second }
        if (y + PHOTO_GAP + height > BOTTOM) newPage() else y += PHOTO_GAP
        var x = MARGIN
        row.zip(sizes).forEach { (bitmap, size) ->
            canvas.drawBitmap(bitmap, null, RectF(x, y, x + size.first, y + size.second), PHOTO_PAINT)
            bitmap.recycle()
            x += size.first + PHOTO_GAP
        }
        y += height
    }

    private fun text(text: String, size: Float, color: Int, bold: Boolean = false, gap: Float = 0f) =
        put(line(text, size, color, bold), gap)

    private fun line(text: String, size: Float, color: Int, bold: Boolean = false): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, (WIDTH - 2 * MARGIN).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(MAX_LINES).setEllipsize(TextUtils.TruncateAt.END).build()
    }

    private fun put(layout: StaticLayout, gap: Float) {
        if (y + gap + layout.height > BOTTOM) newPage() else y += gap
        canvas.withTranslation(MARGIN, y) { layout.draw(this) }
        y += layout.height
    }

    private fun newPage() {
        endPage()
        page = paper.startPage(WIDTH, HEIGHT, ++pages)
        y = MARGIN
    }

    private fun endPage() {
        val current = page ?: return
        val footer = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9f
            color = MUTED
            textAlign = Paint.Align.CENTER
        }
        current.drawText("Ajimi  ·  $pages", WIDTH / 2f, HEIGHT - MARGIN / 2, footer)
        paper.endPage()
        page = null
    }

    companion object {
        /** À l'impression, une photo de 9 cm de large garde environ 180 points par pouce. */
        const val PHOTO_PX = 640

        // Une page A4, en points (1/72 de pouce).
        private const val WIDTH = 595
        private const val HEIGHT = 842
        private const val MARGIN = 40f
        private const val BOTTOM = HEIGHT - MARGIN - 8f
        private const val PLACE_GAP = 26f
        private const val VISIT_ROOM = 60f
        private const val PHOTOS_ACROSS = 2
        private const val PHOTO_GAP = 8f
        private const val PHOTO_HEIGHT = 190f
        private const val MAX_LINES = 4
        private const val TEXT = 0xFF201A18.toInt()
        private const val MUTED = 0xFF6B5F5A.toInt()
        private const val ACCENT = 0xFFB3472A.toInt()
        private const val RULE = 0xFFD8CFCB.toInt()
        private val PHOTO_PAINT = Paint(Paint.FILTER_BITMAP_FLAG)

        /** Ramène [bitmap] à [PHOTO_PX] de côté, sans transparence : le PDF la garderait en double. */
        fun fit(bitmap: Bitmap): Bitmap {
            val ratio = PHOTO_PX.toFloat() / max(bitmap.width, bitmap.height)
            val small = if (ratio >= 1f) {
                bitmap
            } else {
                val scaled = bitmap.scale(max(1, (bitmap.width * ratio).toInt()), max(1, (bitmap.height * ratio).toInt()))
                scaled.also { if (it !== bitmap) bitmap.recycle() }
            }
            return small.apply { setHasAlpha(false) }
        }
    }
}
