package app.ajimi.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Accès réseau minimal du module de mise à jour, remplaçable dans les tests. */
interface UpdateHttp {
    /** @throws IOException en cas d'erreur réseau, de réponse non 200 ou de contenu plus gros que [maxBytes]. */
    suspend fun getText(url: String, maxBytes: Long): String

    /** Télécharge [url] dans [destination]. @throws IOException comme [getText]. */
    suspend fun download(url: String, destination: File, maxBytes: Long, onProgress: (Float) -> Unit)
}

sealed interface CheckResult {
    data object UpToDate : CheckResult
    data class Available(val manifest: UpdateManifest) : CheckResult
    data object NetworkError : CheckResult
    data object InvalidManifest : CheckResult
}

sealed interface DownloadResult {
    data class Verified(val apk: File) : DownloadResult
    data object NetworkError : DownloadResult
    data object ChecksumMismatch : DownloadResult
}

class UpdateChecker(
    private val http: UpdateHttp,
    private val currentVersionCode: Int,
    private val manifestUrl: String = UpdateSource.MANIFEST_URL,
) {
    fun isNewer(manifest: UpdateManifest): Boolean = manifest.versionCode > currentVersionCode

    suspend fun check(): CheckResult {
        val text = try {
            http.getText(manifestUrl, UpdateSource.MAX_MANIFEST_BYTES)
        } catch (_: IOException) {
            return CheckResult.NetworkError
        }
        val manifest = parseManifest(text) ?: return CheckResult.InvalidManifest
        return if (isNewer(manifest)) CheckResult.Available(manifest) else CheckResult.UpToDate
    }

    /**
     * Télécharge l'APK dans [destination] et vérifie son SHA-256. En cas d'échec, le fichier est effacé :
     * un APK dont l'empreinte ne correspond pas n'est jamais proposé à l'installation.
     */
    suspend fun download(manifest: UpdateManifest, destination: File, onProgress: (Float) -> Unit): DownloadResult {
        destination.parentFile?.mkdirs()
        try {
            http.download(manifest.apkUrl, destination, UpdateSource.MAX_APK_BYTES, onProgress)
        } catch (_: IOException) {
            destination.delete()
            return DownloadResult.NetworkError
        }
        if (sha256Of(destination) != manifest.sha256) {
            destination.delete()
            return DownloadResult.ChecksumMismatch
        }
        return DownloadResult.Verified(destination)
    }
}

fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
