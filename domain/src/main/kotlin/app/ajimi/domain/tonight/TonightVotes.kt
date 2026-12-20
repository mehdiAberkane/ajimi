package app.ajimi.domain.tonight

import java.time.LocalDateTime

/** Les choix d'un membre pour une soirée (AJI-103). */
data class Vote(val memberId: String, val restaurantIds: List<String>)

/** Un resto choisi ce soir, par qui ; [common] : choisi par au moins deux membres. */
data class VotedRestaurant(val restaurantId: String, val voters: List<String>) {
    val common: Boolean get() = voters.size >= 2
}

/**
 * « Vote à deux pour ce soir » (AJI-103) : chacun met de côté jusqu'à [MAX_PICKS] restos. Tous les choix sont visibles
 * après la synchro, et les choix communs ressortent. Les votes valent pour une soirée, qui va jusqu'au lendemain 6 h.
 */
object TonightVotes {
    const val MAX_PICKS = 3

    /** Une soirée commence et finit à cette heure : voter à 1 h du matin compte encore pour la veille. */
    const val EVENING_RESET_HOUR = 6L

    private const val ID_PREFIX = "vote:"

    /** Le jour (epoch) de la soirée en cours à [now]. */
    fun evening(now: LocalDateTime): Long = now.minusHours(EVENING_RESET_HOUR).toLocalDate().toEpochDay()

    /** Un seul vote par membre et par soirée, sur tous ses téléphones ; l'id finit par le membre (seul lui peut l'écrire). */
    fun idFor(evening: Long, memberId: String): String = "$ID_PREFIX$evening:$memberId"

    /**
     * Ajoute ou retire [restaurantId] des choix [current].
     * @return les nouveaux choix, ou `null` s'il y en a déjà [MAX_PICKS].
     */
    fun toggle(current: List<String>, restaurantId: String): List<String>? = when {
        restaurantId in current -> current - restaurantId
        current.size >= MAX_PICKS -> null
        else -> current + restaurantId
    }

    /**
     * Les restos choisis ce soir, les communs d'abord, puis les plus choisis ; [me] passe en premier parmi les votants.
     * Un vote reçu avec plus de [MAX_PICKS] choix n'en garde que les premiers.
     */
    fun tally(votes: List<Vote>, me: String?): List<VotedRestaurant> {
        val byRestaurant = LinkedHashMap<String, MutableList<String>>()
        votes.sortedWith(compareBy<Vote> { it.memberId != me }.thenBy { it.memberId }).forEach { vote ->
            vote.restaurantIds.distinct().take(MAX_PICKS).forEach { byRestaurant.getOrPut(it) { mutableListOf() } += vote.memberId }
        }
        return byRestaurant.map { (id, voters) -> VotedRestaurant(id, voters.distinct()) }
            .sortedWith(compareByDescending<VotedRestaurant> { it.voters.size })
    }
}
