package app.ajimi.data.geo

import app.ajimi.domain.geo.Nominatim
import app.ajimi.domain.geo.Place
import app.ajimi.sync.http.SafeHttp
import app.ajimi.ui.components.AppLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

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
class AddressSearch(private val http: HttpsGet, private val now: () -> Long) {
    @Inject constructor() : this(UrlConnectionHttpsGet, System::currentTimeMillis)

    private val mutex = Mutex()
    private var lastRequest = 0L

    suspend fun search(query: String): AddressResult {
        val url = Nominatim.searchUrl(query, language = AppLanguage.tag) ?: return AddressResult.InvalidQuery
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

/** Les garde-fous sont ceux de [SafeHttp]. */
object UrlConnectionHttpsGet : HttpsGet {
    override suspend fun get(url: String, userAgent: String, maxBytes: Long): String {
        val reply = SafeHttp.https.send(url, mapOf("User-Agent" to userAgent), maxBytes = maxBytes, readTimeoutMillis = 15_000)
        if (reply.status != 200) throw IOException("HTTP ${reply.status}")
        return reply.body
    }
}
