package app.ajimi.data.photo

import app.ajimi.sync.Sha256
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalPhotoFilesTest {
    private val files = LocalPhotoFiles(Files.createTempDirectory("ajimi-photos").toFile())
    private val photo = "une photo".encodeToByteArray()
    private val sha = Sha256.of(photo)

    /** AJI-128 */
    @Test
    fun `an empty file left by a power cut is received again`() {
        files.file(sha).writeBytes(ByteArray(0))
        assertFalse(files.exists(sha))
        files.write(sha, photo)
        assertTrue(files.exists(sha))
        assertContentEquals(photo, files.read(sha))
        assertEquals(listOf(sha), files.all())
    }

    @Test
    fun `only a photo that is not what its name says is dropped`() {
        files.write(sha, photo)
        files.discardIfDamaged(sha)
        assertTrue(files.exists(sha))
        files.file(sha).writeText("autre chose")
        files.discardIfDamaged(sha)
        assertFalse(files.exists(sha))
        files.discardIfDamaged(sha)
    }
}
