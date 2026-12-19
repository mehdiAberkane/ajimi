package app.ajimi.ui.restaurant

import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.text.TextKey

/** L'ordre d'une liste de restos (AJI-68). */
enum class RestaurantSort(val wire: String) {
    NEWEST("newest"),
    OLDEST("oldest"),
    NAME("name"),
    SCORE("score"),
    ;

    companion object {
        fun of(wire: String?, tried: Boolean): RestaurantSort = entries.firstOrNull { it.wire == wire } ?: default(tried)

        /** Comme avant AJI-68 : les plus récents d'abord à tester, les mieux notés d'abord parmi les testés. */
        fun default(tried: Boolean): RestaurantSort = if (tried) SCORE else NEWEST
    }
}

/** Les champs d'une fiche sur lesquels on peut filtrer. */
enum class FilterField { CUISINE, DISTRICT, PRICE, TAG, RECOMMENDED_BY }

/**
 * Une valeur proposée dans un filtre : [key] sans accents ni majuscules, [label] tel qu'il est le plus souvent écrit.
 * La clé vide est « non renseigné » (sans type, sans quartier…).
 */
data class FilterValue(val key: String, val label: String, val count: Int)

/**
 * Les filtres choisis (AJI-68) : dans un champ, une fiche passe si elle a l'une des valeurs cochées ;
 * entre les champs, elle doit passer partout.
 */
data class RestaurantFilter(val selected: Map<FilterField, Set<String>> = emptyMap()) {
    val active: Boolean get() = selected.values.any { it.isNotEmpty() }

    fun keys(field: FilterField): Set<String> = selected[field].orEmpty()

    fun toggle(field: FilterField, key: String): RestaurantFilter {
        val keys = keys(field)
        return RestaurantFilter(selected + (field to if (key in keys) keys - key else keys + key))
    }

    fun clear(field: FilterField): RestaurantFilter = RestaurantFilter(selected - field)

    fun matches(restaurant: RestaurantEntity): Boolean =
        selected.all { (field, keys) -> keys.isEmpty() || keysOf(restaurant, field).any { it in keys } }

    companion object {
        /** Les valeurs d'une fiche pour [field], en clés ; une clé vide si le champ n'est pas rempli. */
        fun keysOf(restaurant: RestaurantEntity, field: FilterField): List<String> = labelsOf(restaurant, field).map(TextKey::of)

        private fun labelsOf(restaurant: RestaurantEntity, field: FilterField): List<String> = when (field) {
            FilterField.CUISINE -> listOf(restaurant.cuisine)
            FilterField.DISTRICT -> listOf(restaurant.district)
            FilterField.PRICE -> listOf(restaurant.priceLevel?.takeIf { it in 1..4 }?.toString().orEmpty())
            FilterField.TAG -> restaurant.tags.filter { TextKey.of(it).isNotEmpty() }.ifEmpty { listOf("") }
            FilterField.RECOMMENDED_BY -> listOf(restaurant.recommendedBy)
        }

        /**
         * Les valeurs présentes dans [items] pour [field], avec leur nombre de fiches : « non renseigné » d'abord,
         * puis par ordre alphabétique (par prix croissant pour le prix). Vide si aucune fiche ne remplit ce champ.
         */
        fun options(items: List<RestaurantSummary>, field: FilterField): List<FilterValue> {
            val labels = items.flatMap { summary -> labelsOf(summary.restaurant, field).map { TextKey.of(it) to it.trim() }.distinct() }
            if (labels.all { it.first.isEmpty() }) return emptyList()
            return labels.groupBy({ it.first }, { it.second }).map { (key, written) ->
                val usual = written.groupingBy { it }.eachCount().entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).first().key
                FilterValue(key, usual, written.size)
            }.sortedWith(
                compareBy<FilterValue> { it.key.isNotEmpty() }.thenBy {
                    if (field ==
                        FilterField.PRICE
                    ) {
                        it.key.padStart(2)
                    } else {
                        it.key
                    }
                },
            )
        }
    }
}

/** Trie [items] selon [sort] ; à égalité, par nom, pour un ordre stable. */
fun sortRestaurants(items: List<RestaurantSummary>, sort: RestaurantSort): List<RestaurantSummary> {
    val byName = compareBy<RestaurantSummary> { TextKey.of(it.restaurant.name) }.thenBy { it.restaurant.id }
    return when (sort) {
        RestaurantSort.NEWEST -> items.sortedWith(compareByDescending<RestaurantSummary> { it.restaurant.createdAt }.then(byName))
        RestaurantSort.OLDEST -> items.sortedWith(compareBy<RestaurantSummary> { it.restaurant.createdAt }.then(byName))
        RestaurantSort.NAME -> items.sortedWith(byName)
        RestaurantSort.SCORE -> Ranking.byAverage(items, { it.averageScore }, { it.restaurant.name })
    }
}
