package app.ajimi.domain.restaurant

import java.net.URLEncoder

/** L'adresse à ouvrir dans l'appli de cartes du téléphone. */
object Directions {
    /** La position, sinon l'adresse écrite, sinon le lien Google Maps de la fiche ; `null` si on ne sait pas où c'est. */
    fun uri(name: String, address: String, latitude: Double?, longitude: Double?, sourceUrl: String): String? = when {
        latitude != null && longitude != null && latitude in -90.0..90.0 && longitude in -180.0..180.0 -> {
            // Les parenthèses délimitent le nom de l'épingle.
            val label = name.filterNot { it == '(' || it == ')' }.trim()
            "geo:$latitude,$longitude?q=$latitude,$longitude" + if (label.isEmpty()) "" else "(${encode(label)})"
        }
        address.isNotBlank() -> "geo:0,0?q=" + encode(address.trim())
        SharedLink.isSafeUrl(sourceUrl) && SharedLink.isGoogleMaps(sourceUrl) -> sourceUrl
        else -> null
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
