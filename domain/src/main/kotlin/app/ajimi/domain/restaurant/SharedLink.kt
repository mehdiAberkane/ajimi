package app.ajimi.domain.restaurant

import app.ajimi.domain.geo.LatLng
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** Ce qu'on peut tirer d'un partage (lien Google Maps, OpenStreetMap, Instagram, site…), sans rien télécharger. */
data class SharedPlace(
    val name: String = "",
    val address: String = "",
    val url: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/**
 * Lit le texte partagé vers Ajimi depuis une autre appli. Tout se fait hors ligne, à partir du texte
 * et du lien : la page n'est jamais téléchargée.
 */
object SharedLink {
    const val URL_MAX = 2000
    private const val TEXT_MAX = 5000

    private val urlPattern = Regex("""(?i)\b(https?://[^\s<>"]+|geo:[^\s<>"]+)""")
    private val coordinate = """(-?\d{1,3}\.\d+)"""
    private val googlePlace = Regex("""!3d$coordinate!4d$coordinate""")

    /** « @lat,lon » est le centre de l'écran : près du resto pour la page d'un lieu, n'importe où pour une recherche (AJI-144). */
    private val googleAt = Regex("""/maps/place/[^?#]*@$coordinate,$coordinate""")
    private val queryLatLon = Regex("""[?&](?:q|ll|query)=$coordinate(?:,|%2C)\s*$coordinate""", RegexOption.IGNORE_CASE)
    private val osmMarker = Regex("""[?&]mlat=$coordinate&mlon=$coordinate""")
    private val osmMap = Regex("""#map=\d+/$coordinate/$coordinate""")
    private val googleHost = Regex("""(?:www\.|maps\.)?google\.(?:com|cat|[a-z]{2}|com?\.[a-z]{2})""")
    private val geoUri = Regex("""(?i)^geo:$coordinate,$coordinate""")

    fun parse(text: String, subject: String? = null): SharedPlace {
        val body = text.take(TEXT_MAX)
        val match = urlPattern.find(body)?.value
        val url = match?.let(::trimPunctuation)?.takeIf(::isSafeUrl).orEmpty()

        val lines = body.lines()
            .map { line -> if (match != null) line.replace(match, "") else line }
            .map(RestaurantForm::line)
            .filter { it.isNotEmpty() }

        val name = lines.getOrNull(0)
            ?: nameFromUrl(url)
            ?: subject?.let(RestaurantForm::line)?.takeIf { it.isNotEmpty() && !it.contains("://") }
            ?: ""
        val at = coordinates(url)
        return SharedPlace(
            name = name.take(RestaurantForm.NAME_MAX),
            address = lines.getOrNull(1).orEmpty().take(RestaurantForm.ADDRESS_MAX),
            url = url,
            latitude = at?.latitude,
            longitude = at?.longitude,
        )
    }

    /** Retire la ponctuation collée au lien (« voir https://x.fr. »), sauf une parenthèse qui en fait partie. */
    private fun trimPunctuation(url: String): String {
        var result = url
        while (result.isNotEmpty()) {
            val last = result.last()
            val strip = when (last) {
                '.', ',', ';', ']', '>', '»', '!', '?' -> true
                ')' -> result.count { it == ')' } > result.count { it == '(' }
                else -> false
            }
            if (!strip) break
            result = result.dropLast(1)
        }
        return result
    }

    /** Seuls les liens web (http, https) et les positions (geo:) sont gardés, bornés en longueur. */
    fun isSafeUrl(url: String): Boolean {
        if (url.length > URL_MAX || url.any(Char::isISOControl)) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return when (uri.scheme?.lowercase()) {
            "http", "https" -> !uri.host.isNullOrEmpty()
            "geo" -> true
            else -> false
        }
    }

    /** Un site de Google (`google.com`, `maps.google.fr`, `www.google.co.jp`…), l'hôte étant en minuscules et comparé en entier. */
    fun isGoogleHost(host: String): Boolean = googleHost.matches(host)

    /** Vrai pour un lien Google Maps, long ou court. L'hôte est comparé en entier : `google.exemple.com` n'en est pas un. */
    fun isGoogleMaps(url: String): Boolean {
        if (!isSafeUrl(url)) return false
        val uri = URI(url)
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path.orEmpty()
        val mapsPath = path == "/maps" || path.startsWith("/maps/")
        return when {
            host == "maps.app.goo.gl" -> true
            host == "goo.gl" -> mapsPath
            isGoogleHost(host) -> mapsPath || host.startsWith("maps.")
            else -> false
        }
    }

    private fun nameFromUrl(url: String): String? {
        if (url.isEmpty()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
        val raw = when {
            uri.scheme.equals("geo", ignoreCase = true) ->
                uri.rawSchemeSpecificPart.substringAfter("q=", "").substringBefore('&')
                    .replace(Regex("""^-?[\d.]+,-?[\d.]+\s*"""), "").removeSurrounding("(", ")")
            host.startsWith("google.") || host.startsWith("maps.google.") ->
                segments.getOrNull(segments.indexOf("place") + 1)?.takeIf { "place" in segments }
            host == "instagram.com" -> segments.firstOrNull()?.takeIf { it !in setOf("p", "reel", "reels", "stories", "explore") }
            else -> null
        } ?: return null
        val decoded = runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8) }.getOrNull() ?: return null
        return RestaurantForm.line(decoded.replace('+', ' ')).takeIf { it.isNotEmpty() }
    }

    private fun coordinates(url: String): LatLng? {
        if (url.isEmpty()) return null
        // Une position invalide (« geo:0.0,0.0?q=… ») laisse sa chance au motif suivant.
        return listOf(geoUri, googlePlace, osmMarker, queryLatLon, osmMap, googleAt).firstNotNullOfOrNull { it.find(url)?.let(::position) }
    }

    private fun position(match: MatchResult): LatLng? =
        LatLng.of(match.groupValues[1].toDoubleOrNull(), match.groupValues[2].toDoubleOrNull())
}
