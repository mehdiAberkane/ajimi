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

    @Test
    fun `a spreadsheet keeps its accents whatever wrote it, alone or in a backup`() = runTest {
        val table = "Nom;Adresse\nCafé Zoé;1 rue de l'Été\n"
        fun bytes(name: String, charset: java.nio.charset.Charset) =
            Uri.fromFile(File(dir, name).apply { writeBytes(table.toByteArray(charset)) })
        val read = takeout.read(
            listOf(
                bytes("utf8.csv", Charsets.UTF_8),
                bytes("windows.csv", charset("windows-1252")),
                bytes("utf16.csv", Charsets.UTF_16),
                zip("ajimi.zip", "restaurants.csv" to table, "visites.csv" to "Restaurant;Date;Plat\nx;y;z\n"),
                zip("takeout.zip", "Takeout/YouTube/abonnements.csv" to "Titre;Adresse\nUne chaîne;x\n"),
            ),
        )
        assertEquals(
            List(4) {
                "Café Zoé" to "1 rue de l'Été"
            },
            read.lists.map { it.places.single().fields!! }.map { it.name to it.address },
        )
        assertEquals(1, read.unreadable)
    }
}
