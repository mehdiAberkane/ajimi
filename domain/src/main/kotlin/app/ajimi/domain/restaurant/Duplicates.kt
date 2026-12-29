package app.ajimi.domain.restaurant

import app.ajimi.domain.geo.Distance
import app.ajimi.domain.geo.MapsLinkPosition
import app.ajimi.domain.geo.NearbyCandidate
import app.ajimi.domain.takeout.GoogleSavedLists
import app.ajimi.domain.text.TextKey

/** Ce qu'il faut d'une fiche pour chercher ses doublons. */
data class DuplicateCandidate(
    val id: String,
    val name: String,
    val sourceUrl: String = "",
    val placeId: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/** Pourquoi deux fiches se ressemblent, du plus sûr au moins sûr. */
enum class DuplicateReason {
    /** Le même identifiant Google. */
    SAME_PLACE,

    /** Le même nom, au même endroit (à la précision des positions près). */
    SAME_NAME_NEARBY,

    /** Un nom proche (« Takara », « Restaurant Takara »), au même endroit. */
    CLOSE_NAME_NEARBY,

    /** Le même nom, sans position pour en juger : peut-être deux adresses d'une même enseigne. */
    SAME_NAME,
}

/** Deux fiches peut-être en double. [first] et [second] sont rangés par id : une paire n'a qu'une [key]. */
data class DuplicatePair(val first: String, val second: String, val reason: DuplicateReason) {
    val key: String get() = "$first|$second"

    fun concerns(id: String) = id == first || id == second
}

/**
 * Les fiches peut-être en double (AJI-57). Ce ne sont que des propositions : rien n'est fusionné sans l'accord de
 * l'utilisateur.
 */
object Duplicates {
    /** Deux positions saisies ou géocodées du même lieu ne tombent pas toujours sur la même porte. */
    private const val SAME_NAME_KM = 0.5

    /** La position tirée d'un lien Google Maps peut être à quelques kilomètres ([MapsLinkPosition]). */
    private const val SAME_NAME_APPROXIMATE_KM = 5.0
    private const val CLOSE_NAME_KM = 0.1
    private const val CLOSE_NAME_APPROXIMATE_KM = 1.0

    /** En dessous, un nom proche ne veut rien dire (« Le 5 » dans « Le 5 Avenue »). */
    private const val MIN_LETTERS = 4

    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    /** Des mots qui ne distinguent pas un resto d'un autre. */
    private val common = setOf(
        "restaurant", "resto", "ristorante", "bar", "cafe", "bistrot", "bistro", "brasserie", "chez", "the",
        "le", "la", "les", "l", "un", "une", "de", "du", "des", "d", "et", "a", "au", "aux", "en",
    )

    private class Card(val candidate: DuplicateCandidate) {
        val id = candidate.id
        val key = TextKey.of(candidate.name)
        val words = key.split(notWord).filter { it.isNotEmpty() && it !in common }.toSet()
        val cid = GoogleSavedLists.cid(candidate.sourceUrl)
        val placeId = candidate.placeId.ifEmpty { null }
        private val located = with(candidate) { NearbyCandidate(id, latitude, longitude, sourceUrl).position() }
        val position = located?.at
        val approximate = located?.approximate == true
    }

    /** Les paires, les plus sûres d'abord. [dismissed] : les [DuplicatePair.key] déjà écartées par l'utilisateur. */
    fun find(candidates: List<DuplicateCandidate>, dismissed: Set<String> = emptySet()): List<DuplicatePair> {
        val cards = candidates.map(::Card)
        val found = LinkedHashMap<String, DuplicatePair>()

        fun compare(groups: Collection<List<Card>>) = groups.forEach { group ->
            for (i in group.indices) {
                for (j in i + 1 until group.size) {
                    val (a, b) = listOf(group[i], group[j]).sortedBy { it.id }
                    val key = "${a.id}|${b.id}"
                    if (key in dismissed || key in found) continue
                    reason(a, b)?.let { found[key] = DuplicatePair(a.id, b.id, it) }
                }
            }
        }
        // Seulement les fiches qui ont quelque chose en commun : pas toutes les paires d'un carnet de 2 000 restos.
        compare(cards.filter { it.cid != null }.groupBy { it.cid }.values)
        compare(cards.filter { it.placeId != null }.groupBy { it.placeId }.values)
        compare(cards.filter { it.key.isNotEmpty() }.groupBy { it.key }.values)
        compare(cards.flatMap { card -> card.words.map { it to card } }.groupBy({ it.first }, { it.second }).values)
        return found.values.sortedBy { it.reason }
    }

    /** La fiche de [others] qui ressemble le plus à [new], pas encore enregistrée ; `null` si aucune (AJI-171). */
    fun like(new: DuplicateCandidate, others: List<DuplicateCandidate>): Pair<DuplicateCandidate, DuplicateReason>? {
        val card = Card(new)
        return others.mapNotNull { other ->
            val sameLink = new.sourceUrl.isNotEmpty() && new.sourceUrl == other.sourceUrl
            (if (sameLink) DuplicateReason.SAME_PLACE else reason(card, Card(other)))?.let { other to it }
        }.minByOrNull { it.second }
    }

    /** Deux lieux de même nom sont-ils au même endroit ? `null` si l'un des deux n'a pas de position. */
    fun sameSpot(a: NearbyCandidate, b: NearbyCandidate): Boolean? {
        val (from, fromApproximate) = a.position() ?: return null
        val (to, toApproximate) = b.position() ?: return null
        return Distance.km(from, to) <= sameNameRange(fromApproximate || toApproximate)
    }

    private fun sameNameRange(approximate: Boolean) = if (approximate) SAME_NAME_APPROXIMATE_KM else SAME_NAME_KM

    private fun reason(a: Card, b: Card): DuplicateReason? {
        if ((a.cid != null && a.cid == b.cid) || (a.placeId != null && a.placeId == b.placeId)) return DuplicateReason.SAME_PLACE
        // Deux identifiants Google différents : deux lieux, même avec le même nom.
        if ((a.cid != null && b.cid != null) || (a.placeId != null && b.placeId != null)) return null
        val approximate = a.approximate || b.approximate
        val km = a.position?.let { from -> b.position?.let { Distance.km(from, it) } }
        return when {
            a.key.isNotEmpty() && a.key == b.key -> when {
                km == null -> DuplicateReason.SAME_NAME
                km <= sameNameRange(approximate) -> DuplicateReason.SAME_NAME_NEARBY
                else -> null
            }
            km == null || km > (if (approximate) CLOSE_NAME_APPROXIMATE_KM else CLOSE_NAME_KM) -> null
            areClose(a.words, b.words) -> DuplicateReason.CLOSE_NAME_NEARBY
            else -> null
        }
    }

    /** Les mots de l'un sont tous dans l'autre, et ils disent quelque chose. */
    private fun areClose(a: Set<String>, b: Set<String>): Boolean {
        val (short, long) = if (a.size <= b.size) a to b else b to a
        return short.sumOf { it.length } >= MIN_LETTERS && long.containsAll(short)
    }
}
