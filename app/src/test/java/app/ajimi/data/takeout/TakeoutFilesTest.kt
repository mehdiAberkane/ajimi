package app.ajimi.data.takeout

import android.net.Uri
import app.ajimi.data.takeout.TakeoutFiles.Companion.readAtMost
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class TakeoutFilesTest {
    private val dir = Files.createTempDirectory("takeout").toFile()
    private val takeout = TakeoutFiles(RuntimeEnvironment.getApplication())

    private fun csv(vararg names: String) =
        "Titre,Note,URL,Commentaire\n" + names.joinToString("\n") { "$it,,https://www.google.com/maps/place/$it," }

    private fun file(name: String, text: String): Uri = Uri.fromFile(File(dir, name).apply { writeText(text) })

    private fun zip(name: String, vararg entries: Pair<String, String>): Uri = Uri.fromFile(
        File(dir, name).apply {
            ZipOutputStream(outputStream()).use { zip ->
                entries.forEach { (path, text) ->
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.encodeToByteArray())
                }
            }
        },
    )

    @Test
    fun `lists come from the archive or from loose files, biggest first`() = runTest {
        val read = takeout.read(
            listOf(
                file("Envies.csv", csv("Takara")),
                zip("takeout.ZIP", "Takeout/photo.jpg" to "x", "Takeout/A.csv" to csv("a", "b", "c"), "Takeout/B.csv" to csv("d", "e")),
            ),
        )
        assertEquals(listOf(3, 2, 1), read.lists.map { it.places.size })
        assertEquals(0, read.unreadable)
    }

    @Test
    fun `what cannot be read is counted and does not stop the rest`() = runTest {
        val read = takeout.read(
            listOf(
                file("notes.txt", "bonjour"),
                file("faux.zip", "pas une archive"),
                zip("vide.zip", "Takeout/lisezmoi.html" to "x"),
                Uri.fromFile(File(dir, "absent.csv")),
                file("Envies.csv", csv("Takara")),
            ),
        )
        assertEquals(1, read.lists.size)
        assertEquals(4, read.unreadable)
    }

    @Test
    fun `reading stops at the limit`() {
        assertEquals(10, ByteArray(10).inputStream().readAtMost(10)!!.size)
        assertNull(ByteArray(11).inputStream().readAtMost(10))
    }
}
