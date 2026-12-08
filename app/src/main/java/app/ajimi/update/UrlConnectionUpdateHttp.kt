package app.ajimi.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

/**
 * HTTPS uniquement, sans cookie ni identifiant : GitHub ne reçoit que l'adresse IP et un User-Agent générique.
 * Les redirections (GitHub → stockage des releases) restent en HTTPS.
 */
class UrlConnectionUpdateHttp : UpdateHttp {

    override suspend fun getText(url: String, maxBytes: Long): String = withContext(Dispatchers.IO) {
        open(url).useConnection { stream, _ -> stream.readLimited(maxBytes).decodeToString() }
    }

    override suspend fun download(url: String, destination: File, maxBytes: Long, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            open(url).useConnection { stream, length ->
                if (length > maxBytes) throw IOException("Fichier trop gros")
                destination.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) throw IOException("Fichier trop gros")
                        out.write(buffer, 0, read)
                        if (length > 0) onProgress((total.toFloat() / length).coerceIn(0f, 1f))
                    }
                }
            }
        }

    private fun open(url: String): HttpsURLConnection {
        require(url.startsWith("https://")) { "HTTPS obligatoire" }
        return (URL(url).openConnection() as HttpsURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            useCaches = false
            setRequestProperty("User-Agent", "Ajimi-Updater")
            setRequestProperty("Accept", "application/octet-stream, application/json")
        }
    }

    private inline fun <T> HttpsURLConnection.useConnection(block: (InputStream, Long) -> T): T = try {
        if (responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP $responseCode")
        if (!url.protocol.equals("https", ignoreCase = true)) throw IOException("Redirection hors HTTPS")
        inputStream.use { block(it, contentLengthLong) }
    } finally {
        disconnect()
    }

    private fun InputStream.readLimited(maxBytes: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() > maxBytes) throw IOException("Réponse trop grosse")
        }
        return out.toByteArray()
    }
}
