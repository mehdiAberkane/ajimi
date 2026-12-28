package app.ajimi.data.backup

import android.content.Context
import android.net.Uri
import androidx.core.net.toFile
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import app.ajimi.data.TestNotebook
import app.ajimi.data.places.SecretBox
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.Sha256
import app.ajimi.sync.firebase.TextStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** La sauvegarde de chaque semaine (AJI-156), avec de vraies bases et de vrais fichiers. */
@RunWith(RobolectricTestRunner::class)
class AutoBackupsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val notebook = UuidV7.generate()
    private val phone = TestNotebook(notebook, UuidV7.generate())
    private val dir = Files.createTempDirectory("ajimi-auto").toFile()
    private val phrase = "tomate cheval orage"
    private val day = 24 * 60 * 60 * 1000L
    private val start = 1_800_000_000_000L

    private var stored: String? = null
    private val store = object : TextStore {
        override suspend fun load() = stored
        override suspend fun save(value: String) {
            stored = value
        }
    }
    private var keystoreLost = false
    private val box = object : SecretBox {
        override fun seal(plain: String) = plain.reversed()
        override fun open(sealed: String) = sealed.reversed().takeUnless { keystoreLost }
    }

    private inner class Folder : BackupFolder {
        override fun files() = dir.listFiles().orEmpty().associate { it.name to Uri.fromFile(it) }
        override fun create(name: String): Uri {
            if (full) throw IOException("plein")
            return Uri.fromFile(File(dir, name).also { it.createNewFile() })
        }
        override fun rename(file: Uri, name: String): Uri {
            if (cannotRename) throw IOException("non")
            return File(dir, name).also { file.toFile().renameTo(it) }.toUri()
        }
        override fun delete(file: Uri) {
            file.toFile().delete()
        }
    }

    private var full = false
    private var cannotRename = false
    private val folder = Uri.parse("content://essai/tree/sauvegardes")

    private fun autos() = AutoBackups(context, phone.exporter, ObserveNotebookStatus(phone.meta), phone.meta, store, box) { Folder() }

    private fun names() = dir.list().orEmpty().sorted()

    @AfterTest
    fun close() {
        phone.close()
        dir.deleteRecursively()
    }

    private suspend fun fill() {
        phone.start()
        phone.session.patch(EntityType.RESTAURANT, "r1", mapOf("name" to JsonPrimitive("Chez Lu")))
    }

    @Test
    fun `a week later a backup is there, and the phrase restores it on another phone`() = runTest {
        fill()
        autos().enable(folder, phrase, start)
        autos().runIfDue(start)
        assertEquals(1, names().size)
        // L'app a redémarré : la phrase n'est plus nulle part, la clé suffit.
        autos().runIfDue(start + 6 * day)
        assertEquals(1, names().size)
        autos().runIfDue(start + 7 * day)
        assertEquals(2, names().size)
        assertEquals(start + 7 * day, autos().state.value.last)

        val file = Uri.fromFile(File(dir, names().last()))
        TestNotebook(notebook, UuidV7.generate()).use { other ->
            other.start()
            assertEquals(BackupRestore.NeedsPassphrase(wrong = false), other.importer.restore(file, null) {})
            assertEquals(BackupRestore.NeedsPassphrase(wrong = true), other.importer.restore(file, "tomate cheval nuage") {})
            assertIs<BackupRestore.Done>(other.importer.restore(file, phrase) {})
            assertEquals("Chez Lu", other.db.backupDao().restaurants().single().name)
        }
    }

    @Test
    fun `photos not received yet are told, until a backup has them all`() = runTest {
        fill()
        val photo = "une photo".encodeToByteArray()
        phone.session.patch(EntityType.VISIT, "v1", mapOf("restaurantId" to JsonPrimitive("r1")))
        phone.session.patch(
            EntityType.PHOTO,
            "p1",
            mapOf("visitId" to JsonPrimitive("v1"), "sha256" to JsonPrimitive(Sha256.of(photo))),
        )
        autos().enable(folder, phrase, start)
        autos().runIfDue(start)
        assertEquals(1, autos().state.value.missingPhotos)
        phone.photos.write(Sha256.of(photo), photo)
        autos().runIfDue(start + 7 * day)
        assertEquals(0, autos().state.value.missingPhotos)
    }

    @Test
    fun `three are kept, and other files stay`() = runTest {
        fill()
        File(dir, "ajimi-sauvegarde-2026-01-01.ajimi").writeText("à la main")
        File(dir, "ajimi-auto-ffffff-2026-01-01-000000.ajimi").writeText("un autre téléphone")
        autos().enable(folder, phrase, start)
        repeat(5) { autos().runIfDue(start + it * 7 * day) }
        assertEquals(5, names().size)
        assertTrue("ajimi-sauvegarde-2026-01-01.ajimi" in names() && "ajimi-auto-ffffff-2026-01-01-000000.ajimi" in names())
    }

    @Test
    fun `a failure keeps the old ones, leaves nothing behind and is tried again`() = runTest {
        fill()
        val autos = autos()
        autos.enable(folder, phrase, start)
        repeat(3) { autos.runIfDue(start + it * 7 * day) }
        val before = names()
        for (failure in listOf({ value: Boolean -> full = value }, { value: Boolean -> cannotRename = value })) {
            failure(true)
            autos.runIfDue(start + 21 * day)
            failure(false)
            assertEquals(before, names())
            assertEquals(AutoBackupProblem.FOLDER, autos().state.value.problem)
            assertEquals(start + 14 * day, autos.state.value.last)
        }
        assertFalse(autos.state.value.isLate(start + 21 * day))
        assertTrue(autos.state.value.isLate(start + 30 * day))

        autos.runIfDue(start + 22 * day)
        assertEquals(3, names().size)
        assertNull(autos.state.value.problem)
        assertFalse(autos.state.value.running)
    }

    @Test
    fun `without its key nothing is written, least of all in clear`() = runTest {
        fill()
        val autos = autos()
        autos.enable(folder, phrase, start)
        keystoreLost = true
        autos.runIfDue(start)
        assertEquals(emptyList(), names())
        assertEquals(AutoBackupProblem.KEY, autos.state.value.problem)
    }

    @Test
    fun `the phrase is not stored, and stopping forgets the key but keeps the backups`() = runTest {
        fill()
        val autos = autos()
        autos.runIfDue(start)
        assertEquals(emptyList(), names(), "rien sans l'avoir demandé")
        autos.enable(folder, phrase, start)
        assertFalse(phrase in stored!!.reversed())
        assertFalse(context.getSharedPreferences("auto_backup", Context.MODE_PRIVATE).all.values.any { phrase in it.toString() })
        autos.runIfDue(start)
        autos.disable()
        assertEquals("", stored)
        autos.runIfDue(start + 30 * day)
        assertEquals(1, names().size)
        assertFalse(autos().state.value.isLate(start + 60 * day))
    }

    @Test
    fun `the sync folder is recognised`() = runTest {
        fill()
        phone.meta.set(MetaKey.SYNC_FOLDER, folder.toString())
        assertTrue(autos().isSyncFolder(folder))
        assertFalse(autos().isSyncFolder(Uri.parse("content://essai/tree/autre")))
    }
}
