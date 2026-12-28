package app.ajimi.domain.takeout

import app.ajimi.domain.geo.NearbyCandidate
import app.ajimi.domain.restaurant.Duplicates
import app.ajimi.domain.text.TextKey

/** Où vont les lieux d'une liste. */
enum class ListDestination { TO_TRY, TRIED, IGNORE }

/** Un resto déjà dans le carnet. */
data class ExistingRestaurant(
    val id: String,
    val name: String,
    val sourceUrl: String,
    val tried: Boolean,
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Les liens des fiches fusionnées dans celle-ci : les mêmes lieux chez Google. */
    val mergedUrls: List<String> = emptyList(),
)

/** Ce que l'import compare aux listes ; [discardedUrls] : les liens des fiches supprimées, à ne pas recréer. */
data class NotebookPlaces(val restaurants: List<ExistingRestaurant> = emptyList(), val discardedUrls: Set<String> = emptySet())

/** Une fiche à créer ; [tried] : elle reçoit une visite vide (sans date ni note) pour aller dans « Testés ». */
data class NewRestaurant(val place: SavedPlace, val tried: Boolean)

/** Un lieu qui porte le nom d'une fiche, sans rien pour savoir si c'est le même : à l'utilisateur de dire ([same]). */
data class SameNameQuestion(val place: SavedPlace, val existing: ExistingRestaurant, val same: Boolean)

data class TakeoutImportPlan(
    val toCreate: List<NewRestaurant>,
    /** Restos déjà dans « À tester » qu'une liste range dans « Testés » : ils reçoivent une visite vide. */
    val toMarkTried: List<String>,
    /** Lieux déjà dans le carnet, laissés tels quels. */
    val alreadyPresent: Int,
    /** Lieux dont la fiche a été supprimée du carnet : pas recréés. */
    val discarded: Int = 0,
    val questions: List<SameNameQuestion> = emptyList(),
) {
    val newTried: Int get() = toCreate.count { it.tried }
    val newToTry: Int get() = toCreate.size - newTried
    val isEmpty: Boolean get() = toCreate.isEmpty() && toMarkTried.isEmpty()
}

/**
 * Ce que l'import va faire, sans rien écrire : réimporter les mêmes listes ne crée rien de nouveau.
 *
 * Un lieu est reconnu par son CID Google Maps, ou par son lien. À défaut (fiche saisie à la main, lien sans CID), une
 * fiche de même nom est la même si elle est au même endroit, une autre si elle est ailleurs ; sans position pour en
 * juger, c'est une question. Un lieu présent dans une liste « testés » et une liste « à tester » est testé.
 */
object TakeoutImportPlanner {
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    // Des mots entiers : « fait » n'est pas dans « Bars parfaits ». La négation d'abord : « Pas encore testé ».
    private const val DONE = "(visitee?s?|validee?s?|testee?s?|faite?s?|visited|tried|been)"
    private val notDone = Regex(" (pas|jamais|non|not|never|t) ((encore|deja|ete|yet|been) )*$DONE ")
    private val toTry = Regex(
        " (a (re )?(re)?(visiter|tester|faire|essayer|decouvrir|gouter)|envies?|want to go|to (try|visit|test)) ",
    )
    private val done = Regex(" $DONE ")

    /** Une première proposition d'après le nom de la liste ; l'utilisateur la corrige. Par défaut : ignorée. */
    fun guess(listName: String): ListDestination {
        val words = TextKey.of(listName).split(notWord).filter { it.isNotEmpty() }.joinToString(" ", " ", " ")
        return when {
            notDone.containsMatchIn(words) || toTry.containsMatchIn(words) -> ListDestination.TO_TRY
            done.containsMatchIn(words) -> ListDestination.TRIED
            else -> ListDestination.IGNORE
        }
    }

    /** Un tableur ne contient que des restos : à tester, sauf si son nom dit autre chose. */
    fun guess(list: SavedList): ListDestination =
        guess(list.name).let { if (list.isTable && it == ListDestination.IGNORE) ListDestination.TO_TRY else it }

    /** Ce que l'on sait d'un lieu face au carnet. */
    private sealed interface Match {
        data class Known(val restaurant: ExistingRestaurant) : Match
        data class Unsure(val restaurant: ExistingRestaurant) : Match
        data object Discarded : Match
        data object New : Match
    }

    private class Matcher(notebook: NotebookPlaces) {
        private val byLink = notebook.restaurants.flatMap { r -> (r.mergedUrls + r.sourceUrl).mapNotNull { link(it)?.to(r) } }.toMap()
        private val byName = notebook.restaurants.groupBy { TextKey.of(it.name) }
        private val discarded = notebook.discardedUrls.mapNotNull(::link).toSet()

        /** Ce qui identifie un lien : son CID, sinon le lien lui-même. */
        private fun link(url: String): String? = GoogleSavedLists.cid(url) ?: url.ifEmpty { null }

        fun match(place: SavedPlace): Match {
            val link = link(place.url)
            val hasCid = GoogleSavedLists.cid(place.url) != null
            // Dans un tableur, deux restos peuvent avoir le même site (une chaîne) : le nom doit suivre.
            byLink[link]?.takeIf { place.fields == null || hasCid || TextKey.of(it.name) == TextKey.of(place.name) }
                ?.let { return Match.Known(it) }
            if (link in discarded) return Match.Discarded
            val spot = NearbyCandidate(place.key, place.fields?.latitude, place.fields?.longitude, place.url)
            var unsure: ExistingRestaurant? = null
            for (candidate in byName[TextKey.of(place.name)].orEmpty()) {
                // Deux identifiants Google différents : deux lieux.
                if (hasCid && GoogleSavedLists.cid(candidate.sourceUrl) != null) continue
                val there = with(candidate) { NearbyCandidate(id, latitude, longitude, sourceUrl) }
                when (Duplicates.sameSpot(spot, there)) {
                    true -> return Match.Known(candidate)
                    false -> Unit
                    null -> if (sameAddress(place, candidate)) return Match.Known(candidate) else unsure = unsure ?: candidate
                }
            }
            return unsure?.let { Match.Unsure(it) } ?: Match.New
        }
    }

    /** Le tableur dit la même adresse que la fiche, ou ni l'un ni l'autre n'en a : relu tel quel, il ne pose pas de question. */
    private fun sameAddress(place: SavedPlace, existing: ExistingRestaurant): Boolean {
        val fields = place.fields ?: return false
        return TextKey.of(fields.address.ifEmpty { fields.district }) == TextKey.of(existing.address)
    }

    /** @param answers pour chaque [SavedPlace.key] déjà tranchée : est-ce la fiche du carnet ? */
    fun plan(
        lists: List<Pair<SavedList, ListDestination>>,
        notebook: NotebookPlaces,
        answers: Map<String, Boolean> = emptyMap(),
    ): TakeoutImportPlan {
        val matcher = Matcher(notebook)
        val merged = LinkedHashMap<String, NewRestaurant>()
        val markTried = LinkedHashSet<String>()
        val present = HashSet<String>()
        val discarded = HashSet<String>()
        val questions = LinkedHashMap<String, SameNameQuestion>()

        // Sans réponse : la même, mais une fiche n'est qu'un seul lieu. Le second « Pizza » de la liste en est un autre.
        fun ask(place: SavedPlace, restaurant: ExistingRestaurant) = questions.getOrPut(place.key) {
            val taken = questions.values.any { it.existing.id == restaurant.id }
            SameNameQuestion(place, restaurant, same = answers[place.key] ?: !taken)
        }

        fun add(place: SavedPlace, tried: Boolean) {
            val previous = merged[place.key]
            merged[place.key] = if (previous == null) {
                NewRestaurant(place, tried)
            } else {
                NewRestaurant(previous.place.copy(note = previous.place.note.ifEmpty { place.note }), previous.tried || tried)
            }
        }

        for ((list, destination) in lists) {
            if (destination == ListDestination.IGNORE) continue
            val tried = destination == ListDestination.TRIED
            for (place in list.places) {
                val known = when (val match = matcher.match(place)) {
                    is Match.Known -> match.restaurant
                    is Match.Unsure -> match.restaurant.takeIf { ask(place, it).same }
                    Match.New -> null
                    Match.Discarded -> {
                        discarded += place.key
                        continue
                    }
                }
                if (known == null) {
                    add(place, tried)
                } else {
                    present += known.id
                    if (tried && !known.tried) markTried += known.id
                }
            }
        }
        return TakeoutImportPlan(
            toCreate = merged.values.toList(),
            toMarkTried = markTried.toList(),
            alreadyPresent = (present - markTried).size,
            discarded = discarded.size,
            questions = questions.values.toList(),
        )
    }
}
