package app.ajimi.domain.restaurant

import app.ajimi.domain.dish.DishForm
import app.ajimi.domain.geo.LatLng
import java.net.URLEncoder

/**
 * Ce qu'on envoie à un ami pour lui dire « va là, prends ça » : seulement ce qui l'aide à y aller.
 * Ni les notes personnelles, ni qui l'a recommandé, ni avec qui on y est allé ne sortent du carnet.
 */
data class RestaurantShare(
    val name: String,
    /** « Japonais · €€ · Paris 11e », les parties connues seulement. */
    val details: String,
    val address: String,
    /** Moyenne du carnet sur 10, déjà écrite (« 8,5 »), ou null sans note. */
    val score: String?,
    /** Les plats à prendre, les mieux notés d'abord (au plus [DISHES_MAX]). */
    val dishes: List<String>,
    /** Un lien qui ouvre le lieu : celui de la fiche, sinon une recherche de carte. Null si on ne sait rien. */
    val link: String?,
) {
    companion object {
        const val DISHES_MAX = 3

        /**
         * @param dishes les plats recommandés, du meilleur au moins bon.
         * @param priceLevel 1 à 4.
         */
        fun of(
            name: String,
            address: String,
            district: String,
            cuisine: String,
            priceLevel: Int?,
            sourceUrl: String,
            latitude: Double?,
            longitude: Double?,
            average: Double?,
            dishes: List<String>,
        ): RestaurantShare {
            val price = priceLevel?.let { "€".repeat(it.coerceIn(1, 4)) }
            val details = listOf(cuisine, price.orEmpty(), district)
                .map { it.trim().take(RestaurantForm.SHORT_MAX) }
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
            return RestaurantShare(
                // Bornés comme dans les formulaires : un texte reçu démesuré ne doit pas donner une image géante.
                name = name.trim().take(RestaurantForm.NAME_MAX),
                details = details,
                address = address.trim().take(RestaurantForm.ADDRESS_MAX),
                score = average?.let(Ranking::format),
                dishes = dishes.map {
                    it.trim().take(DishForm.NAME_MAX)
                }.filter(String::isNotEmpty).distinctBy(String::lowercase).take(DISHES_MAX),
                link = link(name, address, sourceUrl, latitude, longitude),
            )
        }

        /**
         * Un lien web de la fiche passe tel quel (un `geo:` ne s'ouvre pas partout) ; sinon un lien
         * Google Maps universel, qui s'ouvre dans l'appli de cartes de l'ami ou son navigateur.
         * L'appli ne le contacte pas : c'est l'ami qui l'ouvrira s'il veut.
         */
        private fun link(name: String, address: String, sourceUrl: String, latitude: Double?, longitude: Double?): String? {
            val url = sourceUrl.trim()
            if (SharedLink.isSafeUrl(url) && url.startsWith("http", ignoreCase = true)) return url
            val query = when {
                LatLng.of(latitude, longitude) != null -> "$latitude,$longitude"
                address.isNotBlank() -> listOf(name.trim(), address.trim()).filter { it.isNotEmpty() }.joinToString(", ")
                else -> return null
            }
            return "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(query, Charsets.UTF_8).replace("+", "%20")
        }
    }
}
