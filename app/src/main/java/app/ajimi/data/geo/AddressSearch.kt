package app.ajimi.data.geo

import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.geo.Nominatim
import app.ajimi.domain.geo.Place
import app.ajimi.domain.geo.StreetNumber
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
    /** @param searched les textes cherchés, dans l'ordre : le dernier a donné [places]. */
    data class Found(val places: List<Place>, val searched: List<String>) : AddressResult
    data object InvalidQuery : AddressResult
    data object Unavailable : AddressResult
}

/** Recherche d'adresse : une requête par seconde au plus, comme le demande Nominatim. */
@Singleton
class AddressSearch(private val http: HttpsGet, private val now: () -> Long) {
    @Inject constructor() : this(UrlConnectionHttpsGet, System::currentTimeMillis)

    private val mutex = Mutex()
    private var lastRequest = 0L

    /** Cherche [query] ; sans résultat, réessaie sans le numéro de rue, puis avec l'adresse seule (AJI-173). */
    suspend fun search(query: String): AddressResult {
        val searched = mutableListOf<String>()
        for (text in StreetNumber.attempts(query)) {
            val url = Nominatim.searchUrl(text, language = AppLanguage.tag) ?: return AddressResult.InvalidQuery
            val places = ask(url, Nominatim::parse) ?: return AddressResult.Unavailable
            searched += text
            if (places.isNotEmpty()) return AddressResult.Found(places, searched)
        }
        return AddressResult.Found(emptyList(), searched)
    }

    /** L'adresse connue la plus proche d'un lieu trouvé ; `null` sans réponse. */
    suspend fun nearest(place: Place): Place? =
        ask(Nominatim.nearestUrl(LatLng(place.latitude, place.longitude), AppLanguage.tag), Nominatim::parseNearest)

    private suspend fun <T : Any> ask(url: String, parse: (String) -> T?): T? = mutex.withLock {
        val wait = lastRequest + Nominatim.MIN_INTERVAL_MILLIS - now()
        if (wait > 0) delay(wait)
        lastRequest = now()
        try {
            parse(http.get(url, Nominatim.USER_AGENT, Nominatim.MAX_RESPONSE_BYTES))
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            // Réponse inattendue (erreur du service, page de maintenance…).
            null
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
