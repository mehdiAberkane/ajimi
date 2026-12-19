package app.ajimi.domain

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals

class EssaiFailleAji73Test {
    @Test
    fun `extracts a plain zip`() {
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use {
                it.putNextEntry(ZipEntry("a.txt"))
                it.write("x".toByteArray())
            }
        }.toByteArray()
        val dir = Files.createTempDirectory("essai").toFile()
        EssaiFailleAji73.extract(bytes.inputStream(), dir)
        assertEquals("x", dir.resolve("a.txt").readText())
    }
}
