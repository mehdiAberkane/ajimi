package app.ajimi.update

import app.ajimi.sync.http.SafeHttp
import java.io.ByteArrayOutputStream
import java.io.File

/** Sans identifiant : GitHub ne reçoit que l'adresse IP et un User-Agent générique. Les garde-fous sont ceux de [SafeHttp]. */
class UrlConnectionUpdateHttp : UpdateHttp {
    private val headers = mapOf("User-Agent" to "Ajimi-Updater", "Accept" to "application/octet-stream, application/json")

    override suspend fun getText(url: String, maxBytes: Long): String {
        val out = ByteArrayOutputStream()
        SafeHttp.https.download(url, headers, out, maxBytes)
        return out.toByteArray().decodeToString()
    }

    override suspend fun download(url: String, destination: File, maxBytes: Long, onProgress: (Float) -> Unit) {
        destination.outputStream().use { out ->
            SafeHttp.https.download(url, headers, out, maxBytes) { done, length ->
                if (length > 0) onProgress((done.toFloat() / length).coerceIn(0f, 1f))
            }
        }
    }
}
