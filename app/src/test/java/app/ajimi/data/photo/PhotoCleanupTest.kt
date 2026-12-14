package app.ajimi.data.photo

import app.ajimi.sync.Sha256
import app.ajimi.sync.folder.DirectoryFileStore
import app.ajimi.sync.folder.FolderSyncBackend
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Une photo retirée quitte le téléphone et le dossier partagé 30 jours plus tard, jamais avant. */
class PhotoCleanupTest {
    private val root = Files.createTempDirectory("ajimi-cleanup").toFile()
    private val shared = File(root, "dossier")
    private val bytes = "une photo".toByteArray()
    private val sha = Sha256.of(bytes)
    private val inFolder = File(shared, "ajimi/carnet/photos/$sha.webp")

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    private inner class Phone(name: String) : PhotoIndex {
        val files = LocalPhotoFiles(File(root, name))
        var used = listOf<String>()
        var gone = listOf<String>()
        var waits = mapOf<String, Long>()
        private val cleanup = PhotoCleanup(files, this)

        override suspend fun referenced() = used
        override suspend fun removed() = gone
        override suspend fun waiting() = waits
        override suspend fun saveWaiting(waiting: Map<String, Long>) {
            waits = waiting
        }

        /** Comme SyncRunner : le téléphone d'abord, puis le transport. */
        suspend fun sync(day: Int, folder: File = shared): PhotoSyncReport {
            cleanup.cleanPhone(day * DAY)
            return PhotoSync(FolderSyncBackend(DirectoryFileStore(folder), "carnet"), files, this, cleanup).run(day * DAY)
        }

        suspend fun cleanPhone(day: Int) = cleanup.cleanPhone(day * DAY)

        fun add() {
            files.write(sha, bytes)
            used = listOf(sha)
            gone = emptyList()
        }

        fun remove() {
            used = emptyList()
            gone = listOf(sha)
        }
    }

    @Test
    fun `a removed photo leaves both phones and the folder after 30 days`() = runTest {
        val julie = Phone("julie").apply { add() }
        val nico = Phone("nico").apply { used = listOf(sha) }
        julie.sync(0)
        nico.sync(0)
        assertTrue(nico.files.exists(sha) && inFolder.isFile)

        julie.remove()
        nico.remove()
        julie.sync(1)
        nico.sync(2)
        julie.sync(30)
        nico.sync(30)
        assertTrue(julie.files.exists(sha) && nico.files.exists(sha) && inFolder.isFile, "pas avant 30 jours")

        assertEquals(1, julie.sync(31).removed)
        assertFalse(julie.files.exists(sha) || inFolder.exists())
        assertTrue(nico.files.exists(sha), "chaque téléphone compte son propre délai")
        nico.sync(32)
        assertFalse(nico.files.exists(sha) || inFolder.exists())
        assertEquals(PhotoSyncReport(0, 0, 0), julie.sync(33))
    }

    @Test
    fun `a photo put back in time is kept and its delay starts again`() = runTest {
        val phone = Phone("julie").apply { add() }
        phone.sync(0)
        phone.remove()
        phone.sync(1)
        phone.add()
        phone.sync(20)
        phone.remove()
        phone.sync(25)
        phone.sync(40)
        assertTrue(phone.files.exists(sha) && inFolder.isFile)
        phone.sync(55)
        assertFalse(phone.files.exists(sha) || inFolder.exists())
    }

    @Test
    fun `a photo of the folder the notebook does not know is never erased`() = runTest {
        Phone("julie").apply { add() }.sync(0)
        val late = Phone("nico")
        late.sync(0)
        assertEquals(0, late.sync(100).removed)
        assertTrue(inFolder.isFile)
    }

    @Test
    fun `a photo put back by the journal read just before is not erased from the folder`() = runTest {
        val phone = Phone("julie").apply { add() }
        phone.sync(0)
        phone.remove()
        phone.sync(1)
        phone.cleanPhone(31)
        // Le journal lu entre les deux rapporte qu'une autre visite s'en sert : on la reprend dans le dossier.
        phone.used = listOf(sha)
        phone.gone = emptyList()
        val sync = PhotoSync(FolderSyncBackend(DirectoryFileStore(shared), "carnet"), phone.files, phone, PhotoCleanup(phone.files, phone))
        assertEquals(PhotoSyncReport(0, 1, 0), sync.run(31 * DAY))
        assertTrue(phone.files.exists(sha) && inFolder.isFile)
    }

    @Test
    fun `without a folder the phone is cleaned, orphan files included`() = runTest {
        val phone = Phone("julie")
        phone.files.write(sha, bytes)
        assertEquals(0, phone.cleanPhone(1))
        assertEquals(0, phone.cleanPhone(30))
        assertEquals(1, phone.cleanPhone(31))
        assertEquals(emptyList(), phone.files.all())
        phone.cleanPhone(32)
        assertEquals(emptyMap(), phone.waits, "plus rien à suivre")
    }

    @Test
    fun `a clock set back does not erase early`() = runTest {
        val phone = Phone("julie").apply { add() }
        phone.remove()
        phone.cleanPhone(100)
        phone.cleanPhone(1)
        assertTrue(phone.files.exists(sha))
    }

    @Test
    fun `a photo erased by mistake comes back, and a new folder gets every photo`() = runTest {
        val phone = Phone("julie").apply { add() }
        phone.sync(0)
        inFolder.delete()
        assertEquals(1, phone.sync(1).uploaded)
        assertTrue(inFolder.isFile)
        assertEquals(1, phone.sync(2, File(root, "nouveau")).uploaded)
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}
