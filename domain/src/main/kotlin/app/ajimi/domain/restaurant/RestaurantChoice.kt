package app.ajimi.domain.restaurant

import app.ajimi.domain.text.TextKey
import kotlinx.serialization.Serializable

/** Un resto du carnet proposé pendant qu'on tape son nom. */
@Serializable
data class RestaurantChoice(val id: String, val name: String) {
    companion object {
        /** Les restos dont le nom contient [query], accents et casse ignorés ; ceux qui commencent par lui d'abord. */
        fun suggest(restaurants: List<RestaurantChoice>, query: String, max: Int = 6): List<RestaurantChoice> {
            val key = TextKey.of(query)
            if (key.isBlank()) return emptyList()
            return restaurants.map { it to TextKey.of(it.name) }
                .filter { (_, name) -> key in name }
                .sortedWith(compareBy<Pair<RestaurantChoice, String>> { (_, name) -> !name.startsWith(key) }.thenBy { it.second })
                .take(max)
                .map { it.first }
        }
    }
}
