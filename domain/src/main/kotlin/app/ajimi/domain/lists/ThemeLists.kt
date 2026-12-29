package app.ajimi.domain.lists

import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.text.TextKey

/** Une liste du carnet (AJI-100) : « Anniversaires », « Tokyo 2027 »… */
data class ThemeList(val id: String, val name: String, val count: Int = 0)

/** Un resto rangé dans une liste active. */
data class ThemeListMembership(val restaurantId: String, val listId: String, val name: String)

/**
 * Les listes thématiques (AJI-100) : nommées, partagées dans le carnet, un resto peut être dans plusieurs.
 * Elles servent de filtre dans les listes de restos, sur la carte et dans « Ce soir ? ».
 */
object ThemeLists {
    const val MAX_LENGTH = 40
    private const val ID_PREFIX = "list:"

    /** Le nom nettoyé, ou `null` s'il est vide ou trop long. */
    fun clean(raw: String): String? = RestaurantForm.line(raw).takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH }

    /** « Tokyo 2027 » et « tokyo  2027 » ont la même clé : c'est la même liste. */
    fun key(name: String): String = TextKey.of(name)

    /**
     * L'id d'une nouvelle liste est déduit de son nom : si deux téléphones créent « Tokyo » chacun de leur côté
     * avant de se synchroniser, ils écrivent la même liste, sans doublon. Une liste renommée garde son id.
     */
    fun idFor(name: String): String = ID_PREFIX + key(name)

    /** L'id d'un resto dans une liste : un seul lien par couple, sur tous les téléphones. */
    fun itemIdFor(listId: String, restaurantId: String): String = "$listId|$restaurantId"

    /** Rangées par nom, accents et casse ignorés. */
    fun sorted(lists: List<ThemeList>): List<ThemeList> = lists.sortedWith(compareBy<ThemeList> { key(it.name) }.thenBy { it.id })

    /** La liste active qui porte déjà ce nom (accents et casse ignorés), ou `null`. */
    fun named(lists: List<ThemeList>, name: String): ThemeList? = key(name).let { k -> lists.firstOrNull { key(it.name) == k } }
}
