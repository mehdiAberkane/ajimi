package app.ajimi.domain.takeout

import app.ajimi.domain.text.TextKey

/** Où vont les lieux d'une liste. */
enum class ListDestination { TO_TRY, TRIED, IGNORE }

/** Un resto déjà dans le carnet. */
data class ExistingRestaurant(val id: String, val name: String, val sourceUrl: String, val tried: Boolean)

/** Une fiche à créer ; [tried] : elle reçoit une visite vide (sans date ni note) pour aller dans « Testés ». */
data class NewRestaurant(val place: SavedPlace, val tried: Boolean)

data class TakeoutImportPlan(
    val toCreate: List<NewRestaurant>,
    /** Restos déjà dans « À tester » qu'une liste range dans « Testés » : ils reçoivent une visite vide. */
    val toMarkTried: List<String>,
    /** Lieux déjà dans le carnet, laissés tels quels. */
    val alreadyPresent: Int,
) {
    val newTried: Int get() = toCreate.count { it.tried }
    val newToTry: Int get() = toCreate.size - newTried
    val isEmpty: Boolean get() = toCreate.isEmpty() && toMarkTried.isEmpty()
}

/**
 * Ce que l'import va faire, sans rien écrire : réimporter les mêmes listes ne crée rien de nouveau.
 *
 * Un lieu est reconnu par son CID Google Maps ; à défaut (fiche saisie à la main, lien sans CID),
 * par son nom normalisé. Un lieu présent dans une liste « testés » et une liste « à tester » est testé.
 */
object TakeoutImportPlanner {
    private val toTryWords = listOf("a visiter", "a tester", "a faire", "a essayer", "envie", "want to go", "to try", "to visit")
    private val triedWords = listOf("visite", "valide", "teste", "fait", "visited", "tried", "been")

    /** Une première proposition d'après le nom de la liste ; l'utilisateur la corrige. Par défaut : ignorée. */
    fun guess(listName: String): ListDestination {
        val key = TextKey.of(listName)
        return when {
            toTryWords.any(key::contains) -> ListDestination.TO_TRY
            triedWords.any(key::contains) -> ListDestination.TRIED
            else -> ListDestination.IGNORE
        }
    }

    fun plan(lists: List<Pair<SavedList, ListDestination>>, existing: List<ExistingRestaurant>): TakeoutImportPlan {
        val byCid = existing.mapNotNull { r -> GoogleSavedLists.cid(r.sourceUrl)?.let { it to r } }.toMap()
        val byName = existing.groupBy { TextKey.of(it.name) }

        fun match(place: SavedPlace): ExistingRestaurant? {
            val cid = GoogleSavedLists.cid(place.url)
            if (cid != null) byCid[cid]?.let { return it }
            // Sans CID commun, le nom suffit seulement face à une fiche qui n'a pas elle-même de CID.
            val sameName = byName[TextKey.of(place.name)].orEmpty()
            return sameName.firstOrNull { cid == null || GoogleSavedLists.cid(it.sourceUrl) == null }
        }

        val merged = LinkedHashMap<String, NewRestaurant>()
        val markTried = LinkedHashSet<String>()
        val present = HashSet<String>()
        for ((list, destination) in lists) {
            if (destination == ListDestination.IGNORE) continue
            val tried = destination == ListDestination.TRIED
            for (place in list.places) {
                val found = match(place)
                if (found != null) {
                    present += found.id
                    if (tried && !found.tried) markTried += found.id
                    continue
                }
                val previous = merged[place.key]
                merged[place.key] = when (previous) {
                    null -> NewRestaurant(place, tried)
                    else -> previous.copy(
                        tried = previous.tried || tried,
                        place = if (previous.place.note.isEmpty() &&
                            place.note.isNotEmpty()
                        ) {
                            previous.place.copy(note = place.note)
                        } else {
                            previous.place
                        },
                    )
                }
            }
        }
        return TakeoutImportPlan(
            toCreate = merged.values.toList(),
            toMarkTried = markTried.toList(),
            alreadyPresent = (present - markTried).size,
        )
    }
}
