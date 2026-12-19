package app.ajimi.data.photo

import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.PhotoRefusedException
import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.crypto.NewerCipherFormatException
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PhotoSyncTest {

    private class Index(val refs: List<String>) : PhotoIndex {
        override suspend fun referenced() = refs
        override suspend fun removed() = emptyList<String>()
        override suspend fun waiting() = emptyMap<String, Long>()
        override suspend fun saveWaiting(waiting: Map<String, Long>) = Unit
    }

    private fun sync(backend: SyncBackend, files: LocalPhotoFiles, index: Index) =
        PhotoSync(backend, files, index, PhotoCleanup(files, index))

    private fun files() = LocalPhotoFiles(Files.createTempDirectory("ajimi-photos").toFile())

    @Test
    fun `a photo taken on one phone reaches the other`() = runTest {
        val backend = InMemorySyncBackend()
        val bytes = "une photo".toByteArray()
        val sha = Sha256.of(bytes)

        val filesA = files().also { it.write(sha, bytes) }
        val indexA = Index(listOf(sha))
        assertEquals(PhotoSyncReport(1, 0, 0), sync(backend, filesA, indexA).run(0))
        // Déjà envoyée : pas renvoyée.
        assertEquals(PhotoSyncReport(0, 0, 0), sync(backend, filesA, indexA).run(0))

        val filesB = files()
        assertEquals(PhotoSyncReport(0, 1, 0), sync(backend, filesB, Index(listOf(sha))).run(0))
        assertContentEquals(bytes, filesB.read(sha))
    }

    @Test
    fun `a photo not arrived yet stays missing`() = runTest {
        val sha = Sha256.of("pas encore là".toByteArray())
        val files = files()
        assertEquals(PhotoSyncReport(0, 0, 1), sync(InMemorySyncBackend(), files, Index(listOf(sha))).run(0))
        assertFalse(files.exists(sha))
    }

    @Test
    fun `local files are checked against their hash`() {
        val files = files()
        assertFailsWith<IllegalArgumentException> { files.write(Sha256.of("a".toByteArray()), "b".toByteArray()) }
        assertFailsWith<IllegalArgumentException> { files.file("../evil") }
    }

    @Test
    fun `a photo the transport refuses does not hold back the others`() = runTest {
        val (big, small) = listOf("trop grosse", "petite").map { it.toByteArray() }
        val shared = InMemorySyncBackend()
        val picky = object : SyncBackend by shared {
            override suspend fun putPhoto(sha256: String, bytes: ByteArray) =
                if (bytes.size > 6) throw PhotoRefusedException() else shared.putPhoto(sha256, bytes)
        }
        val files = files()
        val shas = listOf(big, small).map { bytes -> Sha256.of(bytes).also { files.write(it, bytes) } }
        assertEquals(PhotoSyncReport(1, 0, 0, refused = 1), sync(picky, files, Index(shas)).run(0))
        assertEquals(setOf(shas[1]), shared.photos())
    }

    @Test
    fun `a photo from a newer version does not stop the others`() = runTest {
        val (newer, fine) = listOf("plus récente", "lisible").map { it.toByteArray() }
        val shared = InMemorySyncBackend()
        val shas = listOf(newer, fine).map { bytes -> Sha256.of(bytes).also { shared.putPhoto(it, bytes) } }
        val mixed = object : SyncBackend by shared {
            override suspend fun getPhoto(sha256: String) =
                if (sha256 == shas[0]) throw NewerCipherFormatException() else shared.getPhoto(sha256)
        }
        val files = files()
        assertEquals(PhotoSyncReport(0, 1, 1, newer = 1), sync(mixed, files, Index(shas)).run(0))
        assertContentEquals(fine, files.read(shas[1]))
    }
}
