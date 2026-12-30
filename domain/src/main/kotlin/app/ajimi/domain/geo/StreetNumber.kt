package app.ajimi.domain.geo

import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.text.TextKey

/** Un numéro de rue à proposer, jamais écrit d'office : [typed] s'il vient du texte cherché, sinon c'est celui d'à côté. */
data class NumberProposal(val number: String, val typed: Boolean)

/** Le numéro de rue, qu'OpenStreetMap n'a souvent pas pour un resto (AJI-173). */
object StreetNumber {
    /** Plus loin, l'adresse trouvée n'est plus celle du resto ni de ses voisins. */
    const val MAX_DISTANCE_KM = 0.05
    private const val NUMBER_MAX = 10

    private const val NUMBER = """(?<![\p{L}\d])(\d{1,4}(?:\s?(?:bis|ter|quater)|[a-z])?)"""
    private const val STREETS =
        "rue|r\\.|avenue|av\\.?|boulevard|bd\\.?|bld|place|pl\\.?|quai|cours|all[ée]e|impasse|chemin|route|passage|square|villa|cit[ée]|" +
            "faubourg|fbg|esplanade|promenade|galerie|sentier|ruelle"
    private val beforeStreet = Regex("$NUMBER,?\\s+(?=(?:$STREETS)(?!\\p{L}))", RegexOption.IGNORE_CASE)

    private fun find(text: String): MatchResult? = beforeStreet.find(text)

    /**
     * Les textes à chercher l'un après l'autre, jusqu'à un résultat : tel quel, sans le numéro, puis l'adresse sans le nom.
     * OpenStreetMap ne trouve rien pour « nom + adresse complète » quand il n'a pas le numéro.
     */
    fun attempts(query: String): List<String> {
        val whole = RestaurantForm.line(query)
        val found = find(whole) ?: return listOf(whole)
        return listOf(whole, RestaurantForm.line(whole.removeRange(found.range)), whole.substring(found.range.first)).distinct()
    }

    /** Il manque à [place] un numéro, dans une rue connue. */
    fun isMissing(place: Place): Boolean = place.road.isNotEmpty() && place.houseNumber.isEmpty()

    /** Le numéro écrit dans la recherche, s'il était bien pour cette rue. */
    fun typed(query: String, place: Place): NumberProposal? {
        if (!isMissing(place)) return null
        val text = RestaurantForm.line(query)
        val found = find(text) ?: return null
        val after = TextKey.of(text.substring(found.range.last + 1))
        val road = TextKey.of(place.road)
        val sameRoad = after.startsWith(road) && after.getOrNull(road.length)?.isLetterOrDigit() != true
        return NumberProposal(found.groupValues[1], typed = true).takeIf { sameRoad }
    }

    /** Faut-il demander l'adresse d'à côté ? Pas pour une rue entière : son milieu ne dit rien du resto. */
    fun isWorthAsking(place: Place): Boolean = isMissing(place) && TextKey.of(place.name) != TextKey.of(place.road)

    /** Le numéro de l'adresse [nearest], si elle est dans la même rue et tout près. */
    fun nearby(place: Place, nearest: Place): NumberProposal? {
        val same = isMissing(place) && TextKey.of(nearest.road) == TextKey.of(place.road)
        val km = Distance.km(LatLng(place.latitude, place.longitude), LatLng(nearest.latitude, nearest.longitude))
        return NumberProposal(nearest.houseNumber, typed = false)
            .takeIf { same && km <= MAX_DISTANCE_KM && it.number.length in 1..NUMBER_MAX }
    }

    fun add(number: String, address: String): String = "$number $address"
}
