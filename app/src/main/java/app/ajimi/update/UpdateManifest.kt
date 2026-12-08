package app.ajimi.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Le fichier `latest.json` joint à chaque release GitHub (écrit par .github/workflows/release.yml). */
@Serializable
data class UpdateManifest(
    val version: String,
    val versionCode: Int,
    val sha256: String,
    val apkUrl: String,
    val notes: String = "",
)

object UpdateSource {
    const val REPOSITORY = "https://github.com/mehdiAberkane/ajimi"
    const val MANIFEST_URL = "$REPOSITORY/releases/latest/download/latest.json"

    /** Un APK n'est accepté que s'il vient des releases de ce dépôt. */
    const val APK_URL_PREFIX = "$REPOSITORY/releases/download/"

    const val MAX_MANIFEST_BYTES = 64L * 1024
    const val MAX_APK_BYTES = 150L * 1024 * 1024
}

private val json = Json { ignoreUnknownKeys = true }
private val VERSION = Regex("^\\d+\\.\\d{1,2}\\.\\d{1,2}$")
private val SHA256 = Regex("^[0-9a-f]{64}$")
private val APK_PATH = Regex("^v\\d+\\.\\d{1,2}\\.\\d{1,2}/ajimi-\\d+\\.\\d{1,2}\\.\\d{1,2}\\.apk$")

/** Lit et valide `latest.json` ; `null` s'il est mal formé ou pointe ailleurs que vers nos releases. */
fun parseManifest(text: String): UpdateManifest? {
    val manifest = runCatching { json.decodeFromString<UpdateManifest>(text) }.getOrNull() ?: return null
    val valid = VERSION.matches(manifest.version) &&
        manifest.versionCode > 0 &&
        SHA256.matches(manifest.sha256) &&
        manifest.apkUrl.startsWith(UpdateSource.APK_URL_PREFIX) &&
        APK_PATH.matches(manifest.apkUrl.removePrefix(UpdateSource.APK_URL_PREFIX))
    return manifest.takeIf { valid }
}
