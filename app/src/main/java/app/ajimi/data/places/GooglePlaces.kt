package app.ajimi.data.places

import app.ajimi.domain.restaurant.GooglePlace
import app.ajimi.sync.http.SafeHttp
import app.ajimi.ui.components.AppLanguage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.putJsonArray
import java.io.IOException

class PlacesReply(val status: Int, val body: String)

/** @param body `null` pour un GET. @throws IOException si le réseau manque. */
fun interface PlacesHttp {
    suspend fun send(url: String, headers: Map<String, String>, body: String?): PlacesReply
}

/**
 * Ce qui identifie l'appli auprès de Google, pour une clé restreinte à elle (AJI-104).
 * @param certSha1 l'empreinte SHA-1 du certificat de signature, en hexadécimal majuscule, sans séparateur.
 */
data class AndroidApp(val packageName: String, val certSha1: String) {
    /** L'empreinte telle que la console Google Cloud l'affiche : AA:BB:… */
    val certFingerprint: String get() = certSha1.chunked(2).joinToString(":")
}

/** Pourquoi Google a refusé une demande. */
enum class PlacesRefusal {
    /** La clé n'existe pas, ou est mal copiée. */
    INVALID_KEY,

    /** La clé est restreinte à une autre appli, ou à d'autres API. */
    BLOCKED,

    /** L'API n'est pas activée dans le projet, ou la facturation n'y est pas. */
    API_DISABLED,

    /** Plafond de quota atteint : il faut attendre, ou le relever. */
    QUOTA,
}

class PlacesRefusedException(val reason: PlacesRefusal, val api: PlacesApi) : IOException("Google refuse la demande : $reason")

/**
 * Ce que Google dit d'un lieu, montré tel quel le temps de l'écran (AJI-106). Les textes sont vides quand Google ne
 * les donne pas.
 */
data class PlaceInfo(
    val name: String = "",
    val address: String = "",
    /** Une ligne par jour, déjà mise en forme par Google. */
    val hours: List<String> = emptyList(),
    val phone: String = "",
    val website: String = "",
    val priceLevel: Int? = null,
    val rating: Double? = null,
    val ratingCount: Int = 0,
    val type: String = "",
    val mapsUrl: String = "",
    val closed: Boolean = false,
)

/** Ce que Google a fait d'un lien. */
sealed interface Resolution {
    data class Found(val placeId: String) : Resolution

    /** Google ne relie ce lien à aucun lieu : inutile de le redemander. */
    data object Unknown : Resolution

    /** Erreur passagère chez Google, ou dont on ne sait rien : à redemander. */
    data object Later : Resolution
}

/** Les deux API dont Ajimi se sert, à activer toutes les deux. */
enum class PlacesApi { MAPS_TOOLS, PLACES }

/**
 * Les appels à Google Places (AJI-104), en HTTP direct comme pour Firebase.
 *
 * Seul le Place ID peut être gardé : tout le reste ne sert que le temps d'un affichage (conditions de Google, § 3.3.2).
 * La clé ne passe que dans l'en-tête `X-Goog-Api-Key`, jamais dans l'adresse : elle n'apparaît ainsi dans aucun journal.
 */
class GooglePlaces(private val http: PlacesHttp, private val app: AndroidApp?) {

    /**
     * Essaie la clé sur les deux API, sans rien coûter : un lien à résoudre (gratuit), et une fiche réduite à son id
     * (palier « IDs Only », gratuit).
     * @throws PlacesRefusedException si l'une des deux la refuse.
     */
    suspend fun check(key: String) {
        resolveOrRefuse(key, listOf(SAMPLE_URL), acceptBadUrl = true)
        val reply = http.send("$PLACES/places/$SAMPLE_PLACE", headers(key) + ("X-Goog-FieldMask" to "id"), null)
        // Un lieu disparu (404) ou un id refusé (400 sans raison de clé) prouvent quand même que la clé passe.
        if (reply.status !in 200..299 && reply.status != 404) refusal(reply, PlacesApi.PLACES, acceptBadRequest = true)
    }

    /**
     * Ce que Google fait de chaque lien donné, dans le même ordre. Au plus [MAX_URLS] liens par appel.
     * @throws PlacesRefusedException si la clé est refusée ou le quota atteint. @throws IOException sinon.
     */
    suspend fun resolve(key: String, urls: List<String>): List<Resolution> {
        require(urls.size in 1..MAX_URLS) { "De 1 à $MAX_URLS liens" }
        return resolveOrRefuse(key, urls, acceptBadUrl = false)
    }

    private suspend fun resolveOrRefuse(key: String, urls: List<String>, acceptBadUrl: Boolean): List<Resolution> {
        val body = buildJsonObject { putJsonArray("urls") { urls.forEach { add(JsonPrimitive(it)) } } }
        val reply = http.send("$MAPS_TOOLS/v1:resolveMapsUrls", headers(key) + ("Content-Type" to "application/json"), body.toString())
        if (reply.status !in 200..299) {
            refusal(reply, PlacesApi.MAPS_TOOLS, acceptBadRequest = acceptBadUrl)
            return urls.map { Resolution.Unknown }
        }
        val answer = parse(reply.body)
        val entities = answer?.get("entities") as? JsonArray
        val failures = answer?.get("failedRequests") as? JsonObject
        // Ni résultat ni erreur : une panne, ou une réponse qui a changé de forme. Elle ne dit rien des liens (AJI-126).
        if (entities == null && failures == null) throw IOException("Réponse illisible")
        return urls.indices.map { index ->
            val place = (entities?.getOrNull(index) as? JsonObject)?.string("place")?.removePrefix("places/")
            val code = ((failures?.get(index.toString()) as? JsonObject)?.get("code") as? JsonPrimitive)?.contentOrNull
            when {
                place != null && GooglePlace.isId(place) -> Resolution.Found(place)
                code in FINAL_CODES -> Resolution.Unknown
                else -> Resolution.Later
            }
        }
    }

    /**
     * Les infos d'un lieu, pour l'écran seulement : jamais en base (conditions de Google, § 3.3.2).
     * @return `null` si le lieu n'existe plus chez Google.
     * @throws PlacesRefusedException si la clé est refusée ou le quota atteint. @throws IOException sinon.
     */
    suspend fun details(key: String, placeId: String): PlaceInfo? {
        require(GooglePlace.isId(placeId)) { "Place ID invalide" }
        val reply = http.send(
            "$PLACES/places/$placeId?languageCode=${AppLanguage.tag}",
            headers(key) + ("X-Goog-FieldMask" to DETAIL_FIELDS),
            null,
        )
        if (reply.status == 404) return null
        if (reply.status !in 200..299) {
            refusal(reply, PlacesApi.PLACES, acceptBadRequest = false)
        }
        val place = parse(reply.body) ?: throw IOException("Réponse illisible")
        val hours = (place["regularOpeningHours"] as? JsonObject)?.get("weekdayDescriptions") as? JsonArray
        return PlaceInfo(
            name = (place["displayName"] as? JsonObject)?.string("text").orEmpty(),
            address = place.string("formattedAddress").orEmpty(),
            hours = hours.orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            phone = place.string("nationalPhoneNumber").orEmpty(),
            website = place.string("websiteUri").orEmpty(),
            priceLevel = PRICE_LEVELS[place.string("priceLevel")],
            rating = (place["rating"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it in 1.0..5.0 },
            ratingCount = (place["userRatingCount"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0,
            type = (place["primaryTypeDisplayName"] as? JsonObject)?.string("text").orEmpty(),
            mapsUrl = place.string("googleMapsUri").orEmpty(),
            closed = place.string("businessStatus") == "CLOSED_PERMANENTLY",
        )
    }

    private fun headers(key: String): Map<String, String> = buildMap {
        put("X-Goog-Api-Key", key)
        app?.let {
            put("X-Android-Package", it.packageName)
            put("X-Android-Cert", it.certSha1)
        }
    }

    /** Lève l'erreur qui correspond à [reply], sauf une demande mal formée quand [acceptBadRequest]. */
    private fun refusal(reply: PlacesReply, api: PlacesApi, acceptBadRequest: Boolean) {
        val error = parse(reply.body)?.get("error") as? JsonObject
        val reasons = (error?.get("details") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.string("reason") }
        val status = error?.string("status")
        val reason = when {
            reasons.any { it == "API_KEY_INVALID" } -> PlacesRefusal.INVALID_KEY
            reply.status == 429 || status == "RESOURCE_EXHAUSTED" -> PlacesRefusal.QUOTA
            reasons.any { it == "SERVICE_DISABLED" || it == "BILLING_DISABLED" } -> PlacesRefusal.API_DISABLED
            reply.status == 401 || reply.status == 403 -> PlacesRefusal.BLOCKED
            reply.status == 400 && acceptBadRequest -> return
            else -> throw IOException("Google a répondu ${reply.status}")
        }
        throw PlacesRefusedException(reason, api)
    }

    companion object {
        const val MAX_URLS = 20

        /** Les champs demandés, et rien d'autre : chacun peut changer le palier facturé. */
        private const val DETAIL_FIELDS = "displayName,formattedAddress,regularOpeningHours.weekdayDescriptions,nationalPhoneNumber," +
            "websiteUri,priceLevel,rating,userRatingCount,primaryTypeDisplayName,googleMapsUri,businessStatus"

        /** Les gammes de prix de Google, sur l'échelle d'Ajimi (€ à €€€€). */
        private val PRICE_LEVELS = mapOf(
            "PRICE_LEVEL_INEXPENSIVE" to 1,
            "PRICE_LEVEL_MODERATE" to 2,
            "PRICE_LEVEL_EXPENSIVE" to 3,
            "PRICE_LEVEL_VERY_EXPENSIVE" to 4,
        )

        /**
         * INVALID_ARGUMENT et NOT_FOUND : c'est le lien qui ne va pas. Google ne dit pas quels codes il renvoie, ni lesquels
         * sont définitifs (documentation lue le 28/12/2026) : tous les autres se redemandent.
         */
        private val FINAL_CODES = setOf("3", "5")
        private const val MAPS_TOOLS = "https://mapstools.googleapis.com"
        private const val PLACES = "https://places.googleapis.com/v1"

        /** Le lieu d'exemple de la documentation de Google. */
        private const val SAMPLE_PLACE = "ChIJj61dQgK6j4AR4GeTYWZsKWw"
        private const val SAMPLE_URL = "https://www.google.com/maps/place/Googleplex/@37.422,-122.084,17z"

        /** La forme des clés Google : « AIza » puis 35 caractères. */
        private val KEY = Regex("AIza[0-9A-Za-z_-]{35}")

        fun looksLikeKey(key: String): Boolean = KEY.matches(key)

        private val json = Json { ignoreUnknownKeys = true }

        internal fun parse(body: String): JsonObject? = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()

        internal fun JsonObject.string(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull
    }
}

/** Les garde-fous sont ceux de [SafeHttp]. */
object UrlConnectionPlacesHttp : PlacesHttp {
    private const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024

    override suspend fun send(url: String, headers: Map<String, String>, body: String?): PlacesReply =
        SafeHttp.https.send(url, headers, body, MAX_RESPONSE_BYTES).let { PlacesReply(it.status, it.body) }
}
