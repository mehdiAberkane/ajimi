package app.ajimi.domain.visit

import app.ajimi.domain.text.TextKey

/** Partager l'addition d'une visite (AJI-102) : quelqu'un a invité, sinon chacun paie la même part. */
object Bill {
    const val MAX_PARTY = 50
    val partySizes = 1..MAX_PARTY

    /**
     * La part de chacun, arrondie au centime du dessus pour que le compte y soit.
     * @return `null` s'il n'y a rien à partager : pas de prix, une seule personne, un nombre inconnu, ou une invitation.
     */
    fun share(priceCents: Long?, partySize: Int?, invited: Boolean): Long? {
        if (invited || priceCents == null || priceCents <= 0) return null
        if (partySize == null || partySize !in partySizes || partySize == 1) return null
        return (priceCents + partySize - 1) / partySize
    }
}

/** Qui a invité, et combien de fois. [name] est vide pour quelqu'un que le carnet ne connaît plus. */
data class InvitationCount(val name: String, val mine: Boolean, val times: Int)

object Invitations {
    /**
     * @param invitedBy pour chaque visite, l'id du membre ou de la personne qui a invité, vide si personne.
     * @param names id → nom des membres et des personnes du carnet.
     */
    fun tally(invitedBy: List<String>, names: Map<String, String>, me: String?): List<InvitationCount> = invitedBy
        .filter { it.isNotEmpty() }
        .groupingBy { if (it == me || it in names) it else "" }
        .eachCount()
        .map { (id, times) -> InvitationCount(names[id].orEmpty(), id.isNotEmpty() && id == me, times) }
        .sortedWith(compareByDescending<InvitationCount> { it.times }.thenBy { TextKey.of(it.name) })
}
