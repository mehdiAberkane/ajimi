package app.ajimi.data.booklet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.domain.booklet.Booklet
import app.ajimi.domain.booklet.BookletDish
import app.ajimi.domain.booklet.BookletPlace
import app.ajimi.domain.booklet.BookletVisit
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** La mise en page du livret (AJI-165), sur des images : Robolectric ne sait pas écrire un PDF. Lieux inventés. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BookletWriterTest {
    private val folder = Files.createTempDirectory("livret").toFile()
    private val photos = LocalPhotoFiles(folder.resolve("photos"))
    private val target = folder.resolve("livret.pdf").apply { createNewFile() }
    private val pages = mutableListOf<Bitmap>()
    private val paper = object : Paper {
        override fun startPage(width: Int, height: Int, number: Int): Canvas {
            assertEquals(pages.size + 1, number)
            return Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also(pages::add))
        }

        override fun endPage() = Unit

        override fun writeTo(output: OutputStream) = output.write(pages.size)

        override fun close() = Unit
    }
    private val writer = BookletWriter(RuntimeEnvironment.getApplication(), photos) { paper }

    private fun Bitmap.count(color: Int) = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }.count {
        it ==
            color
    }

    private fun photo(color: Int): String {
        val bitmap = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 80, it) }.toByteArray()
        return store(bytes)
    }

    private fun store(bytes: ByteArray): String {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        photos.write(sha, bytes)
        return sha
    }

    private fun booklet(places: Int, vararg photos: String) = Booklet(
        "Tokyo 2027",
        (1..places).map { i ->
            val visit = BookletVisit(20_000L + i, listOf("Alex" to 8), List(12) { BookletDish("Plat $it", 7.5) }, photos.toList())
            BookletPlace("Resto $i", "Thaï · €€", "$i rue Inventée", listOf(visit))
        },
    )

    @Test
    fun `a photo is drawn at its proportions, and the missing ones are counted`() = runTest {
        val seen = mutableListOf<Int>()
        val written = writer.write(
            booklet(1, photo(RED), store("pas une image".encodeToByteArray()), "f".repeat(64)),
            Uri.fromFile(target),
        ) {
            seen += it
        }
        val red = pages.sumOf { it.count(RED) }
        assertTrue(red in 240 * 180..255 * 192, "$red points rouges : 4/3, la moitié de la largeur")
        assertEquals(1, target.readBytes().single().toInt())
        assertEquals(2, written.photosLeftOut, "une illisible, une pas encore reçue")
        assertEquals(listOf(0), seen)
    }

    @Test
    fun `a long booklet takes several pages`() = runTest {
        writer.write(booklet(12), Uri.fromFile(target)) {}
        assertTrue(pages.size in 3..6, "${pages.size} pages")
        // Rien ne touche le bord : le contenu s'arrête avant la marge du bas.
        pages.forEach { page -> assertEquals(0, Bitmap.createBitmap(page, 0, 806, 200, 36).let { it.width * it.height - it.count(0) }) }
    }

    @Test
    fun `a booklet stopped on the way is an error, not a short booklet`() = runTest {
        assertFailsWith<IllegalStateException> { writer.write(booklet(3), Uri.fromFile(target)) { if (it == 1) error("arrêt") } }
        assertEquals(0, target.length())
    }

    private companion object {
        const val RED = 0xFFFF0000.toInt()
    }
}
