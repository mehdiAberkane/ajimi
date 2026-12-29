package app.ajimi.domain.restaurant

import app.ajimi.domain.lists.ThemeListMembership
import app.ajimi.domain.text.TextKey

/** Ce qu'il faut savoir d'un resto pour le trier et le filtrer, d'où qu'il vienne. */
interface ListedRestaurant {
    val id: String
    val name: String
    val cuisine: String
    val district: String
    val priceLevel: Int?
    val tags: List<String>
    val recommendedBy: String
    val createdAt: Long

    /** Moyenne sur 10, `null` sans note. */
    val averageScore: Double?
}

/** L'ordre d'une liste de restos (AJI-68). */
enum class RestaurantSort(val wire: String) {
    NEWEST("newest"),
    OLDEST("oldest"),
    NAME("name"),
    SCORE("score"),
    ;

    companion object {
        /** @param tried « Testés » ou « À tester » ; `null` pour tout le carnet (AJI-169). */
        fun of(wire: String?, tried: Boolean?): RestaurantSort = entries.firstOrNull { it.wire == wire } ?: default(tried)

        /** Les mieux notés d'abord parmi les testés, sinon les plus récents. */
        fun default(tried: Boolean?): RestaurantSort = if (tried == true) SCORE else NEWEST
    }
}

/** Les champs d'une fiche sur lesquels on peut filtrer. */
enum class FilterField { LIST, CUISINE, DISTRICT, PRICE, TAG, RECOMMENDED_BY }

/** Resto → les listes thématiques où il est rangé (AJI-100). */
typealias Memberships = Map<String, List<ThemeListMembership>>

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

    fun matches(restaurant: ListedRestaurant, lists: Memberships = emptyMap()): Boolean =
        selected.all { (field, keys) -> keys.isEmpty() || keysOf(restaurant, field, lists).any { it in keys } }

    companion object {
        /**
         * Les valeurs d'une fiche pour [field], en clés ; une clé vide si le champ n'est pas rempli.
         * Pour une liste, la clé est son id : un renommage ne défait pas le filtre.
         */
        fun keysOf(restaurant: ListedRestaurant, field: FilterField, lists: Memberships = emptyMap()): List<String> =
            if (field == FilterField.LIST) {
                lists[restaurant.id].orEmpty().map { it.listId }.ifEmpty { listOf("") }
            } else {
                labelsOf(restaurant, field).map(TextKey::of)
            }

        private fun labelsOf(restaurant: ListedRestaurant, field: FilterField): List<String> = when (field) {
            FilterField.LIST -> emptyList()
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
        fun options(items: List<ListedRestaurant>, field: FilterField, lists: Memberships = emptyMap()): List<FilterValue> {
            if (field == FilterField.LIST) return listOptions(items, lists)
            val labels = items.flatMap { summary -> labelsOf(summary, field).map { TextKey.of(it) to it.trim() }.distinct() }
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

/** Les listes des restos de [items], par nom, et « dans aucune liste » d'abord ; vide si aucun n'est rangé. */
private fun listOptions(items: List<ListedRestaurant>, lists: Memberships): List<FilterValue> {
    val rows = items.flatMap { summary -> lists[summary.id].orEmpty() }
    if (rows.isEmpty()) return emptyList()
    val unlisted = items.count { lists[it.id].isNullOrEmpty() }
    val named = rows.groupBy { it.listId }.map { (id, group) -> FilterValue(id, group.first().name, group.size) }
        .sortedWith(compareBy<FilterValue> { TextKey.of(it.label) }.thenBy { it.key })
    return listOfNotNull(FilterValue("", "", unlisted).takeIf { unlisted > 0 }) + named
}

/** Trie [items] selon [sort] ; à égalité, par nom, pour un ordre stable. */
fun <T : ListedRestaurant> sortRestaurants(items: List<T>, sort: RestaurantSort): List<T> {
    if (sort == RestaurantSort.SCORE) return Ranking.byAverage(items, { it.averageScore }, { it.name })
    val named = items.map { it to TextKey.of(it.name) }
    val byName = compareBy<Pair<T, String>> { it.second }.thenBy { it.first.id }
    val order = when (sort) {
        RestaurantSort.NEWEST -> compareByDescending<Pair<T, String>> { it.first.createdAt }.then(byName)
        RestaurantSort.OLDEST -> compareBy<Pair<T, String>> { it.first.createdAt }.then(byName)
        else -> byName
    }
    return named.sortedWith(order).map { it.first }
}
