package app.ajimi.domain.person

import app.ajimi.domain.restaurant.RestaurantForm
import java.text.Normalizer

/**
 * Les personnes du carnet (« avec qui ») : de simples prénoms, propres au carnet,
 * jamais tirés des contacts du téléphone.
 */
object PersonName {
    const val MAX_LENGTH = 40
    private const val ID_PREFIX = "person:"
    private val marks = Regex("\\p{M}+")

    /** Le nom nettoyé, ou `null` s'il est vide ou trop long. */
    fun clean(raw: String): String? = RestaurantForm.line(raw).takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH }

    /** « Zoé  Martin » et « zoe martin » ont la même clé : c'est la même personne. */
    fun key(name: String): String =
        Normalizer.normalize(RestaurantForm.line(name), Normalizer.Form.NFD).replace(marks, "").lowercase()

    /**
     * L'id d'une personne est déduit de son nom : si les deux téléphones créent « Julie » chacun
     * de leur côté avant de se synchroniser, ils écrivent la même ligne, sans doublon.
     */
    fun idFor(name: String): String = ID_PREFIX + key(name)

    /** Les personnes dont un mot commence par [query] (accents et casse ignorés), les plus proches d'abord. */
    fun <T> suggest(items: List<T>, query: String, name: (T) -> String, limit: Int = 5): List<T> {
        val q = key(query)
        if (q.isEmpty()) return emptyList()
        return items
            .mapNotNull { item ->
                val k = key(name(item))
                when {
                    k.startsWith(q) -> 0 to item
                    k.split(' ').any { it.startsWith(q) } -> 1 to item
                    else -> null
                }
            }
            .sortedWith(compareBy<Pair<Int, T>> { it.first }.thenBy { key(name(it.second)) })
            .take(limit)
            .map { it.second }
    }
}
