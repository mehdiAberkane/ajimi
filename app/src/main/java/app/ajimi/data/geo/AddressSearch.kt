package app.ajimi.data.geo

import app.ajimi.domain.geo.Nominatim
import app.ajimi.domain.geo.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.HttpsURLConnection

/** Une requête HTTPS GET qui renvoie du texte, bornée en taille. */
fun interface HttpsGet {
    suspend fun get(url: String, userAgent: String, maxBytes: Long): String
}

sealed interface AddressResult {
    data class Found(val places: List<Place>) : AddressResult
    data object InvalidQuery : AddressResult
    data object Unavailable : AddressResult
}

/** Recherche d'adresse : une requête par seconde au plus, comme le demande Nominatim. */
@Singleton
class AddressSearch(
    private val http: HttpsGet,
    private val now: () -> Long,
) {
    @Inject constructor() : this(UrlConnectionHttpsGet, System::currentTimeMillis)

    private val mutex = Mutex()
    private var lastRequest = 0L

    suspend fun search(query: String): AddressResult {
        val url = Nominatim.searchUrl(query) ?: return AddressResult.InvalidQuery
        return mutex.withLock {
            val wait = lastRequest + Nominatim.MIN_INTERVAL_MILLIS - now()
            if (wait > 0) delay(wait)
            lastRequest = now()
            try {
                AddressResult.Found(Nominatim.parse(http.get(url, Nominatim.USER_AGENT, Nominatim.MAX_RESPONSE_BYTES)))
            } catch (_: IOException) {
                AddressResult.Unavailable
            } catch (_: IllegalArgumentException) {
                // Réponse inattendue (erreur du service, page de maintenance…).
                AddressResult.Unavailable
            }
        }
    }
}

/** HTTPS uniquement, sans cookie ni cache, redirections refusées. */
object UrlConnectionHttpsGet : HttpsGet {
    override suspend fun get(url: String, userAgent: String, maxBytes: Long): String = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "HTTPS obligatoire" }
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    if (out.size() + read > maxBytes) throw IOException("Réponse trop grosse")
                    out.write(buffer, 0, read)
                }
                out.toByteArray().decodeToString()
            }
        } finally {
            connection.disconnect()
        }
    }
}
