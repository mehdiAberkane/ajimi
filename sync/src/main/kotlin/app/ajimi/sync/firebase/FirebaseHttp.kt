package app.ajimi.sync.firebase

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** @param date l'heure du serveur, en millisecondes, ou `null` s'il ne l'a pas donnée. */
class HttpReply(val status: Int, val body: String, val date: Long?)

/** Une demande POST. Toute l'API utilisée ici passe par là. @throws IOException si le réseau manque. */
fun interface FirebaseHttp {
    suspend fun post(url: String, contentType: String, token: String?, body: String): HttpReply
}

/** HTTPS uniquement, sans cookie ni cache, redirections refusées, réponse bornée, et rien qui décrive le téléphone. */
object UrlConnectionFirebaseHttp : FirebaseHttp {
    private const val MAX_RESPONSE_BYTES = 32 * 1024 * 1024

    override suspend fun post(url: String, contentType: String, token: String?, body: String): HttpReply {
        require(url.startsWith("https://")) { "HTTPS obligatoire" }
        return send(url, contentType, token, body)
    }

    internal suspend fun send(url: String, contentType: String, token: String?, body: String): HttpReply = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 60_000
            connection.useCaches = false
            connection.doOutput = true
            connection.setRequestProperty("User-Agent", "Ajimi-Android")
            connection.setRequestProperty("Content-Type", contentType)
            connection.setRequestProperty("Accept", "application/json")
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            val bytes = body.encodeToByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            HttpReply(status, stream?.use(::read).orEmpty(), connection.date.takeIf { it > 0 })
        } finally {
            connection.disconnect()
        }
    }

    private fun read(stream: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) return out.toByteArray().decodeToString()
            if (out.size() + count > MAX_RESPONSE_BYTES) throw IOException("Réponse trop grosse")
            out.write(buffer, 0, count)
        }
    }
}
