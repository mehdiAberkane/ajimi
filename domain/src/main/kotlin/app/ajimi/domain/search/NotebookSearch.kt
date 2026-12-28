package app.ajimi.domain.search

import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.text.TextKey

/** Où un texte a été trouvé. L'ordre est celui dans lequel on choisit l'extrait à montrer. */
enum class SearchField {
    NAME,
    CUISINE,
    DISTRICT,
    DISH,
    DISH_COMMENT,
    OPINION,
    VISIT_COMMENT,
    NOTE,
    RECOMMENDED_BY,
    TAGS,
    ADDRESS,
    ;

    /** Déjà visible sur la ligne du resto : inutile d'en montrer un extrait. */
    val alwaysShown: Boolean get() = this == NAME || this == CUISINE || this == DISTRICT
}

/** Un bout de texte qui explique pourquoi un resto est dans les résultats. */
data class SearchExcerpt(val field: SearchField, val text: String)

data class SearchHit(val restaurantId: String, val excerpt: SearchExcerpt?)

/**
 * Recherche dans tout le carnet, en mémoire. Tous les mots doivent s'y trouver, dans n'importe quel champ du resto,
 * sans tenir compte des accents ni des majuscules.
 */
class NotebookSearch private constructor(private val entries: List<Entry>) {

    private class IndexedText(val field: SearchField, val text: String) {
        val key = key(text)
    }

    private class Entry(val id: String, val texts: List<IndexedText>) {
        val nameKey = texts.firstOrNull { it.field == SearchField.NAME }?.key.orEmpty()
    }

    /** Les restos dont le nom commence par la recherche, puis ceux dont le nom la contient, puis les autres. */
    fun find(query: String): List<SearchHit> {
        val wanted = key(query.take(QUERY_MAX))
        if (wanted.isEmpty()) return emptyList()
        val words = wanted.split(' ').distinct()
        return entries
            .filter { e -> words.all { word -> e.texts.any { word in it.key } } }
            .sortedWith(
                compareBy<Entry> { e ->
                    when {
                        e.nameKey.startsWith(wanted) -> 0
                        words.all { it in e.nameKey } -> 1
                        else -> 2
                    }
                }.thenBy { it.nameKey },
            )
            .map { SearchHit(it.id, excerpt(it, words)) }
    }

    private fun excerpt(entry: Entry, words: List<String>): SearchExcerpt? {
        val hidden = words.filter { word -> entry.texts.none { it.field.alwaysShown && word in it.key } }
        // Le texte qui contient le plus de mots ; à égalité, le premier.
        val best = entry.texts.filter { !it.field.alwaysShown }
            .maxByOrNull { text -> hidden.count { it in text.key } }
            ?: return null
        val word = hidden.firstOrNull { it in best.key } ?: return null
        return SearchExcerpt(best.field, around(best.text, word))
    }

    companion object {
        const val QUERY_MAX = 100
        private const val EXCERPT_MAX = 90
        private const val WORDS_BEFORE = 4

        /** @param restaurants les textes de chaque resto, par id ; les textes vides sont ignorés. */
        fun index(restaurants: Map<String, List<Pair<SearchField, String>>>): NotebookSearch = NotebookSearch(
            restaurants.map { (id, texts) ->
                Entry(id, texts.filter { it.second.isNotBlank() }.map { IndexedText(it.first, it.second) }.sortedBy { it.field })
            },
        )

        /** Comme [TextKey], et « bœuf » se trouve aussi en tapant « boeuf », avec ou sans apostrophe courbe. */
        private fun key(text: String): String = TextKey.of(text).replace("œ", "oe").replace("æ", "ae").replace('’', '\'')

        /** Le passage du texte autour du premier mot trouvé. */
        private fun around(text: String, word: String): String {
            val all = RestaurantForm.line(text).split(' ')
            val start = (all.indexOfFirst { word in key(it) } - WORDS_BEFORE).coerceAtLeast(0)
            val rest = all.drop(start).joinToString(" ")
            return (if (start > 0) "…" else "") + if (rest.length > EXCERPT_MAX) rest.take(EXCERPT_MAX).trimEnd() + "…" else rest
        }
    }
}
