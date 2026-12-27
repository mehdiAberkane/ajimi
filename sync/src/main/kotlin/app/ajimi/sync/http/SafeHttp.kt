package app.ajimi.sync.http

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Le seul accès au réseau de l'app (AJI-153) : adresses, Google Places, Firebase et mises à jour passent tous par ici, avec les
 * mêmes garde-fous. HTTPS uniquement, sans cookie ni cache, délais bornés, réponse bornée, redirections refusées sauf
 * demande contraire, et rien qui décrive le téléphone.
 */
class SafeHttp internal constructor(private val schemes: Set<String>) {

    /** @param date l'heure du serveur, en millisecondes, ou `null` s'il ne l'a pas donnée. */
    class Reply(val status: Int, val body: String, val date: Long?)

    /**
     * Un GET, ou un POST si [body] est donné. Une réponse d'erreur est rendue telle quelle, avec son [Reply.status].
     * @throws IOException si le réseau manque, ou si la réponse dépasse [maxBytes].
     */
    suspend fun send(
        url: String,
        headers: Map<String, String>,
        body: String? = null,
        maxBytes: Long,
        readTimeoutMillis: Int = READ_TIMEOUT_MILLIS,
    ): Reply = withContext(Dispatchers.IO) {
        val connection = open(url, headers, readTimeoutMillis)
        try {
            if (body != null) {
                val bytes = body.encodeToByteArray()
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            val out = ByteArrayOutputStream()
            stream?.use { it.copyBounded(out, maxBytes) }
            Reply(status, out.toByteArray().decodeToString(), connection.date.takeIf { it > 0 })
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Télécharge [url] dans [out], en suivant au plus [MAX_REDIRECTS] redirections : GitHub renvoie les fichiers d'une release
     * vers son stockage. Chacune est contrôlée comme la première adresse.
     * @param onProgress appelé avec (reçu, total), le total valant -1 s'il est inconnu.
     * @throws IOException si le réseau manque, si la réponse n'est pas 200, ou dépasse [maxBytes].
     */
    suspend fun download(
        url: String,
        headers: Map<String, String>,
        out: OutputStream,
        maxBytes: Long,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        var next = url
        repeat(MAX_REDIRECTS + 1) {
            val connection = open(next, headers, READ_TIMEOUT_MILLIS)
            try {
                when (val status = connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val length = connection.contentLengthLong
                        if (length > maxBytes) throw IOException(TOO_BIG)
                        connection.inputStream.use { stream -> stream.copyBounded(out, maxBytes) { onProgress(it, length) } }
                        return@withContext
                    }
                    in REDIRECTS -> {
                        val location = connection.getHeaderField("Location") ?: throw IOException("Redirection sans adresse")
                        next = URL(URL(next), location).toString()
                        if (!allowed(next)) throw IOException("Redirection hors HTTPS")
                    }
                    else -> throw IOException("HTTP $status")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Trop de redirections")
    }

    private fun allowed(url: String) = schemes.any { url.startsWith("$it://", ignoreCase = true) }

    private fun open(url: String, headers: Map<String, String>, readTimeoutMillis: Int): HttpURLConnection {
        require(allowed(url)) { "HTTPS obligatoire" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            // Jamais suivies par Java, qui ne les contrôle pas : voir [download].
            instanceFollowRedirects = false
            connectTimeout = CONNECT_TIMEOUT_MILLIS
            readTimeout = readTimeoutMillis
            useCaches = false
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
    }

    /** Copie au plus [maxBytes] octets, et s'arrête si l'appelant est annulé. */
    private suspend fun InputStream.copyBounded(out: OutputStream, maxBytes: Long, onProgress: (Long) -> Unit = {}) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = read(buffer)
            if (count < 0) return
            total += count
            if (total > maxBytes) throw IOException(TOO_BIG)
            out.write(buffer, 0, count)
            onProgress(total)
        }
    }

    companion object {
        val https = SafeHttp(setOf("https"))

        /** Pour les tests, dont le serveur est sur cette machine. */
        internal val local = SafeHttp(setOf("http"))

        const val READ_TIMEOUT_MILLIS = 30_000
        private const val CONNECT_TIMEOUT_MILLIS = 15_000
        private const val USER_AGENT = "Ajimi-Android"
        private const val TOO_BIG = "Réponse trop grosse"
        internal const val MAX_REDIRECTS = 5
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
