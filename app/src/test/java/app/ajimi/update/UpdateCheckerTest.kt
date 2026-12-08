package app.ajimi.update

import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateCheckerTest {

    private val apkBytes = "faux apk".encodeToByteArray()
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }
    private val apkUrl = "${UpdateSource.APK_URL_PREFIX}v0.2.0/ajimi-0.2.0.apk"

    private fun manifestJson(
        version: String = "0.2.0",
        versionCode: Int = 200,
        sha256: String = apkSha,
        url: String = apkUrl,
    ) = """{"version":"$version","versionCode":$versionCode,"sha256":"$sha256","apkUrl":"$url","notes":"- nouveautés"}"""

    private class FakeHttp(
        private val manifest: String? = null,
        private val apk: ByteArray? = null,
    ) : UpdateHttp {
        override suspend fun getText(url: String, maxBytes: Long): String = manifest ?: throw IOException("hors ligne")
        override suspend fun download(url: String, destination: File, maxBytes: Long, onProgress: (Float) -> Unit) {
            destination.writeBytes(apk ?: throw IOException("coupure"))
            onProgress(1f)
        }
    }

    private fun tempApk(): File = Files.createTempDirectory("ajimi").toFile().resolve("update.apk")

    @Test
    fun `a newer release is offered`() = runTest {
        val result = UpdateChecker(FakeHttp(manifestJson()), currentVersionCode = 100).check()
        assertEquals("0.2.0", assertIs<CheckResult.Available>(result).manifest.version)
    }

    @Test
    fun `same or older release means up to date`() = runTest {
        assertEquals(CheckResult.UpToDate, UpdateChecker(FakeHttp(manifestJson()), 200).check())
        assertEquals(CheckResult.UpToDate, UpdateChecker(FakeHttp(manifestJson()), 300).check())
    }

    @Test
    fun `network failure is reported`() = runTest {
        assertEquals(CheckResult.NetworkError, UpdateChecker(FakeHttp(manifest = null), 100).check())
    }

    @Test
    fun `malformed or foreign manifests are refused`() = runTest {
        val bad = listOf(
            "pas du json",
            "{}",
            manifestJson(sha256 = "1234"),
            manifestJson(version = "2.0"),
            manifestJson(versionCode = 0),
            manifestJson(url = "https://evil.example/ajimi-0.2.0.apk"),
            manifestJson(url = "https://github.com/someone-else/ajimi/releases/download/v0.2.0/ajimi-0.2.0.apk"),
            manifestJson(url = "${UpdateSource.APK_URL_PREFIX}v0.2.0/../../evil.apk"),
        )
        bad.forEach { json ->
            assertEquals(CheckResult.InvalidManifest, UpdateChecker(FakeHttp(json), 100).check(), json)
        }
    }

    @Test
    fun `a verified download is kept`() = runTest {
        val manifest = assertNotNull(parseManifest(manifestJson()))
        val dest = tempApk()
        val result = UpdateChecker(FakeHttp(apk = apkBytes), 100).download(manifest, dest) {}
        assertIs<DownloadResult.Verified>(result)
        assertTrue(dest.exists())
    }

    @Test
    fun `a download whose checksum differs is deleted`() = runTest {
        val manifest = assertNotNull(parseManifest(manifestJson()))
        val dest = tempApk()
        val result = UpdateChecker(FakeHttp(apk = "autre contenu".encodeToByteArray()), 100).download(manifest, dest) {}
        assertEquals(DownloadResult.ChecksumMismatch, result)
        assertFalse(dest.exists())
    }

    @Test
    fun `an interrupted download is deleted`() = runTest {
        val manifest = assertNotNull(parseManifest(manifestJson()))
        val dest = tempApk()
        val result = UpdateChecker(FakeHttp(apk = null), 100).download(manifest, dest) {}
        assertEquals(DownloadResult.NetworkError, result)
        assertFalse(dest.exists())
    }

    @Test
    fun `parse ignores unknown fields`() {
        assertNotNull(parseManifest(manifestJson().dropLast(1) + ""","extra":true}"""))
        assertNull(parseManifest(""))
    }
}
