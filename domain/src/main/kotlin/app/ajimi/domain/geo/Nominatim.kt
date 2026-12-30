package app.ajimi.domain.geo

import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.restaurant.PhoneNumber
import app.ajimi.domain.restaurant.RestaurantForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Un résultat de recherche d'adresse. */
data class Place(
    val name: String,
    val address: String,
    val district: String,
    val latitude: Double,
    val longitude: Double,
    /** Le libellé complet, pour choisir parmi les résultats. */
    val label: String,
    /** Les horaires saisis dans OpenStreetMap (`opening_hours`), s'il y en a. */
    val openingHours: String = "",
    /** Le téléphone saisi dans OpenStreetMap, s'il y en a un. */
    val phone: String = "",
    val road: String = "",
    val houseNumber: String = "",
)

/**
 * Recherche d'adresse avec Nominatim (OpenStreetMap), selon ses conditions d'utilisation :
 * une requête par seconde au plus, sur action de l'utilisateur (pas de recherche à chaque lettre),
 * un User-Agent qui nomme l'appli, et l'attribution « © OpenStreetMap ».
 *
 * Est envoyé le texte cherché ; et, s'il manque le numéro de rue du résultat choisi, sa position, qui vient d'OpenStreetMap
 * (AJI-173). Jamais la position du téléphone, ni identifiant, ni adresse e-mail.
 */
object Nominatim {
    const val QUERY_MAX = 200
    const val MIN_INTERVAL_MILLIS = 1_100L
    const val MAX_RESPONSE_BYTES = 256L * 1024
    const val USER_AGENT = "Ajimi-Android"
    private const val BASE = "https://nominatim.openstreetmap.org"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    /**
     * L'adresse de la requête, ou `null` si le texte est vide ou trop long.
     * @param language celle des adresses rendues.
     */
    fun searchUrl(query: String, limit: Int = 5, language: String = "fr"): String? {
        val q = RestaurantForm.line(query)
        if (q.isEmpty() || q.length > QUERY_MAX) return null
        val encoded = URLEncoder.encode(q, StandardCharsets.UTF_8)
        return "$BASE/search?format=jsonv2&addressdetails=1&extratags=1&limit=${limit.coerceIn(1, 10)}&accept-language=$language&q=$encoded"
    }

    /** L'adresse connue la plus proche de [at], la position d'un resto dans OpenStreetMap. */
    fun nearestUrl(at: LatLng, language: String = "fr"): String =
        "$BASE/reverse?format=jsonv2&addressdetails=1&layer=address&zoom=18&accept-language=$language&lat=${at.latitude}&lon=${at.longitude}"

    @Serializable
    private data class Result(
        val lat: String = "",
        val lon: String = "",
        val name: String = "",
        @kotlinx.serialization.SerialName("display_name") val displayName: String = "",
        val address: Map<String, String> = emptyMap(),
        val extratags: Map<String, String?>? = null,
    )

    /** @throws kotlinx.serialization.SerializationException si la réponse n'est pas celle attendue. */
    fun parse(body: String): List<Place> = json.decodeFromString<List<Result>>(body).mapNotNull(::place)

    /** La réponse à [nearestUrl] ; `null` s'il n'y a rien autour. */
    fun parseNearest(body: String): Place? = place(json.decodeFromString<Result>(body))

    private fun place(r: Result): Place? {
        val at = LatLng.of(r.lat.toDoubleOrNull(), r.lon.toDoubleOrNull()) ?: return null
        val a = r.address
        val road = a["road"] ?: a["pedestrian"] ?: a["square"]
        val street = listOfNotNull(a["house_number"], road).joinToString(" ")
        val city = listOfNotNull(a["postcode"], a["city"] ?: a["town"] ?: a["village"] ?: a["municipality"]).joinToString(" ")
        val address = listOf(street, city).filter { it.isNotBlank() }.joinToString(", ")
        return Place(
            name = clean(r.name, RestaurantForm.NAME_MAX),
            address = clean(address.ifBlank { r.displayName }, RestaurantForm.ADDRESS_MAX),
            district = clean(a["suburb"] ?: a["city_district"] ?: a["neighbourhood"] ?: a["quarter"] ?: "", RestaurantForm.SHORT_MAX),
            latitude = at.latitude,
            longitude = at.longitude,
            label = clean(r.displayName, 300),
            openingHours = clean(r.extratags?.get("opening_hours").orEmpty(), OpeningHours.MAX_LENGTH),
            phone = PhoneNumber.first(r.extratags?.let { it["phone"] ?: it["contact:phone"] }.orEmpty()),
            road = clean(road.orEmpty(), RestaurantForm.ADDRESS_MAX),
            houseNumber = clean(a["house_number"].orEmpty(), RestaurantForm.SHORT_MAX),
        )
    }

    private fun clean(text: String, max: Int) = RestaurantForm.line(text).take(max)
}
