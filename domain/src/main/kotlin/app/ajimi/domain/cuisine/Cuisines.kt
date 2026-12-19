package app.ajimi.domain.cuisine

import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.text.TextKey

/** Un type de cuisine enregistré dans le carnet, y compris supprimé. */
data class CuisineRow(val id: String, val name: String, val deleted: Boolean)

/** Le type de cuisine écrit sur la fiche d'un resto. */
data class CuisineUse(val restaurantId: String, val cuisine: String)

/** Un type proposé, et le nombre de restos qui le portent. */
data class Cuisine(val name: String, val restaurants: Int)

/**
 * Ce qu'il faut écrire dans le carnet, dans cet ordre : les types ajoutés, les restos (id → type), les types supprimés.
 * Interrompu en route, il reste un type en trop, jamais un resto qui a perdu le sien.
 */
data class CuisineChange(
    val added: List<CuisineRow> = emptyList(),
    val restaurants: Map<String, String> = emptyMap(),
    val removed: List<CuisineRow> = emptyList(),
) {
    val isEmpty: Boolean get() = added.isEmpty() && restaurants.isEmpty() && removed.isEmpty()
}

/**
 * La liste des types de cuisine (AJI-67), partagée entre les membres.
 *
 * - La liste de départ ([DEFAULTS]) vit dans le code : rien n'est écrit tant qu'on n'y touche pas.
 *   Renommer ou supprimer un de ses types écrit une ligne, qui prend sa place.
 * - L'id d'un type est déduit de son nom : deux téléphones qui ajoutent « Péruvien » chacun de leur côté
 *   écrivent la même ligne.
 * - Un type porté par un resto est toujours dans la liste, même s'il en a été retiré ailleurs au même moment :
 *   aucun type saisi n'est perdu ni caché.
 *
 * Deux noms qui ne diffèrent que par les accents ou les majuscules sont le même type.
 */
object Cuisines {
    const val MAX_LENGTH = RestaurantForm.SHORT_MAX
    private const val ID_PREFIX = "cuisine:"

    val DEFAULTS: List<String> = listOf(
        "Américain", "Burger", "Chinois", "Coréen", "Crêperie", "Espagnol", "Français", "Fruits de mer", "Grec", "Indien",
        "Italien", "Japonais", "Libanais", "Marocain", "Mexicain", "Pizzeria", "Portugais", "Thaï", "Turc", "Végétarien", "Vietnamien",
    )

    /** Le nom nettoyé, ou `null` s'il est vide ou trop long. */
    fun clean(raw: String): String? = RestaurantForm.line(raw).takeIf { key(it).isNotEmpty() && it.length <= MAX_LENGTH }

    fun key(name: String): String = TextKey.of(name)

    fun idFor(name: String): String = ID_PREFIX + key(name)

    /** Les types à proposer, par ordre alphabétique. */
    fun list(rows: List<CuisineRow>, uses: List<CuisineUse>): List<Cuisine> {
        val used = uses.filter { key(it.cuisine).isNotEmpty() }.groupBy { key(it.cuisine) }
        val names = used.mapValues { (_, group) -> usualSpelling(group) } + listed(rows)
        return names.entries.sortedBy { it.key }.map { (key, name) -> Cuisine(name, used[key]?.size ?: 0) }
    }

    /** Les types dont le nom contient [query], accents et majuscules ignorés. */
    fun search(list: List<Cuisine>, query: String): List<Cuisine> = key(query).let { q -> list.filter { q in key(it.name) } }

    /** Ajoute un type ; rien à écrire s'il est déjà dans la liste ou si le nom est invalide. */
    fun add(rows: List<CuisineRow>, rawName: String): CuisineChange {
        val name = clean(rawName) ?: return CuisineChange()
        if (key(name) in listed(rows)) return CuisineChange()
        return CuisineChange(added = listOf(CuisineRow(idFor(name), name, deleted = false)))
    }

    /**
     * Renomme un type et met à jour ses restos. Si le nouveau nom est déjà un type de la liste, les deux sont réunis.
     * @return `null` si le nouveau nom est invalide.
     */
    fun rename(rows: List<CuisineRow>, uses: List<CuisineUse>, from: String, rawTo: String): CuisineChange? {
        val to = clean(rawTo) ?: return null
        if (key(from) != key(to)) {
            val target = listed(rows)[key(to)] ?: to
            return remove(rows, uses, from, target).copy(added = add(rows, to).added)
        }
        // Seuls les accents ou les majuscules changent : c'est la même ligne.
        val same = rows.filter { !it.deleted && key(it.name) == key(to) }
            .ifEmpty { listOf(CuisineRow(idFor(to), name = "", deleted = false)) }
        return CuisineChange(
            added = same.filter { it.name != to }.map { it.copy(name = to) },
            restaurants = moved(uses, to, to),
        )
    }

    /** Retire un type de la liste ; ses restos prennent [replacement], ou n'ont plus de type. */
    fun remove(rows: List<CuisineRow>, uses: List<CuisineUse>, name: String, replacement: String = ""): CuisineChange {
        val active = rows.filter { !it.deleted && key(it.name) == key(name) }
        // Un type de la liste de départ, encore jamais modifié : la ligne écrite le masque.
        val default = DEFAULTS.filter { d -> key(d) == key(name) && rows.none { it.id == idFor(d) } }
            .map { CuisineRow(idFor(it), it, deleted = true) }
        return CuisineChange(
            restaurants = moved(uses, name, replacement),
            removed = active.map { it.copy(deleted = true) } + default,
        )
    }

    /**
     * Donne le type [rawName] à plusieurs restos d'un coup (AJI-69), ou leur retire leur type si le nom est vide.
     * [current] donne le type actuel de chaque resto choisi ; avec [keepExisting], ceux qui en ont déjà un le gardent.
     * Le type prend l'écriture de la liste, et y est ajouté s'il est nouveau.
     * @return `null` si le nom est invalide.
     */
    fun assign(rows: List<CuisineRow>, current: Map<String, String>, rawName: String, keepExisting: Boolean): CuisineChange? {
        val name = if (rawName.isBlank()) "" else (clean(rawName) ?: return null)
        val spelled = if (name.isEmpty()) "" else listed(rows)[key(name)] ?: name
        val restaurants = current.filter { (_, cuisine) -> (!keepExisting || cuisine.isEmpty()) && cuisine != spelled }
            .mapValues { spelled }
        if (restaurants.isEmpty()) return CuisineChange()
        return CuisineChange(added = if (name.isEmpty()) emptyList() else add(rows, name).added, restaurants = restaurants)
    }

    /** Les restos de [current] qui perdraient un autre type en prenant [name]. */
    fun replaced(current: Map<String, String>, name: String): Int = current.values.count { it.isNotEmpty() && key(it) != key(name) }

    /** Réécrit les types saisis à la main comme dans la liste : « japonais » et « JAPONAIS » deviennent « Japonais ». */
    fun tidy(rows: List<CuisineRow>, uses: List<CuisineUse>): CuisineChange {
        val names = list(rows, uses).associate { key(it.name) to it.name }
        val changes = uses.mapNotNull { use ->
            names[key(use.cuisine)]?.takeIf { it != use.cuisine }?.let { use.restaurantId to it }
        }
        return CuisineChange(restaurants = changes.toMap())
    }

    /** Les types enregistrés et ceux de départ, par clé. */
    private fun listed(rows: List<CuisineRow>): Map<String, String> {
        val names = mutableMapOf<String, String>()
        rows.filter { !it.deleted && key(it.name).isNotEmpty() }
            .sortedWith(compareBy({ it.id != idFor(it.name) }, { it.id }))
            .forEach { names.putIfAbsent(key(it.name), it.name) }
        val ids = rows.mapTo(HashSet()) { it.id }
        DEFAULTS.filter { idFor(it) !in ids }.forEach { names.putIfAbsent(key(it), it) }
        return names
    }

    /** L'écriture la plus courante ; à égalité, la même sur tous les téléphones. */
    private fun usualSpelling(group: List<CuisineUse>): String = group.groupingBy { it.cuisine }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .first().key

    private fun moved(uses: List<CuisineUse>, from: String, to: String): Map<String, String> =
        uses.filter { key(it.cuisine) == key(from) && it.cuisine != to }.associate { it.restaurantId to to }
}
