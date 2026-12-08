package app.ajimi.data.photo

import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.Sha256
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PhotoSyncTest {

    private class Index(var refs: List<String>) : PhotoIndex {
        val sent = mutableSetOf<String>()
        override suspend fun referenced() = refs
        override suspend fun uploaded() = sent.toSet()
        override suspend fun markUploaded(sha256: String) {
            sent += sha256
        }
    }

    private fun files() = LocalPhotoFiles(Files.createTempDirectory("ajimi-photos").toFile())

    @Test
    fun `a photo taken on one phone reaches the other`() = runTest {
        val backend = InMemorySyncBackend()
        val bytes = "une photo".toByteArray()
        val sha = Sha256.of(bytes)

        val filesA = files().also { it.write(sha, bytes) }
        val indexA = Index(listOf(sha))
        assertEquals(PhotoSyncReport(1, 0, 0), PhotoSync(backend, filesA, indexA).run())
        // Déjà envoyée : pas renvoyée.
        assertEquals(PhotoSyncReport(0, 0, 0), PhotoSync(backend, filesA, indexA).run())

        val filesB = files()
        assertEquals(PhotoSyncReport(0, 1, 0), PhotoSync(backend, filesB, Index(listOf(sha))).run())
        assertContentEquals(bytes, filesB.read(sha))
    }

    @Test
    fun `a photo not arrived yet stays missing`() = runTest {
        val sha = Sha256.of("pas encore là".toByteArray())
        val files = files()
        assertEquals(PhotoSyncReport(0, 0, 1), PhotoSync(InMemorySyncBackend(), files, Index(listOf(sha))).run())
        assertFalse(files.exists(sha))
    }

    @Test
    fun `local files are checked against their hash`() {
        val files = files()
        assertFailsWith<IllegalArgumentException> { files.write(Sha256.of("a".toByteArray()), "b".toByteArray()) }
        assertFailsWith<IllegalArgumentException> { files.file("../evil") }
    }
}
