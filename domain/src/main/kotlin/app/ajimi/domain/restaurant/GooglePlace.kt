package app.ajimi.domain.restaurant

import app.ajimi.domain.takeout.GoogleSavedLists
import java.net.URI

/** Le lien Maps d'une fiche, à faire reconnaître par Google. */
data class PlaceLink(val restaurantId: String, val url: String) {
    /** Ce que l'on garde d'un lien que Google n'a pas reconnu : un autre lien sur la même fiche sera réessayé. */
    val memory: String get() = "$restaurantId $url"
}

/** Le Place ID de Google (AJI-105) : le seul contenu de Google que ses conditions permettent de garder. */
object GooglePlace {
    const val ID_MAX = 300

    /** Un Place ID ne sort pas de ces caractères ; il finit dans une adresse, donc rien d'autre ne passe. */
    private val id = Regex("[A-Za-z0-9_-]{10,$ID_MAX}")

    fun isId(value: String): Boolean = id.matches(value)

    /** Un lien que Google sait relier à un lieu : Google Maps, ou un lien de partage `maps.app.goo.gl`. */
    fun canResolve(url: String): Boolean {
        if (GoogleSavedLists.isGoogleMapsUrl(url)) return true
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme?.lowercase() == "https" && uri.host?.lowercase() == "maps.app.goo.gl" && url.length <= 2_000
    }

    /**
     * Les [limit] prochaines fiches à faire reconnaître, dans l'ordre donné : un lien Google, pas encore de Place ID,
     * et pas déjà refusé ([unresolved], voir [PlaceLink.memory]).
     */
    fun pending(links: List<PlaceLink>, unresolved: Set<String>, limit: Int): List<PlaceLink> =
        links.asSequence().filter { canResolve(it.url) && it.memory !in unresolved }.take(limit).toList()
}
