package app.ajimi.domain.outing

/** Une sortie passée, dans un resto du carnet. */
data class PastOuting(val id: String, val restaurantId: String, val dateEpochDay: Long)

/** « C'était comment ? » (AJI-96) : les sorties dont la visite reste à noter. */
object OutingFollowUp {
    /** On demande le lendemain ; le surlendemain encore, si le téléphone était éteint. */
    const val DAYS = 2L

    /**
     * @param lastVisits resto → le jour de sa dernière visite datée, de n'importe quel membre.
     * @param asked sortie → le jour qu'elle avait quand on l'a demandée : reportée, elle est redemandée.
     */
    fun toAsk(outings: List<PastOuting>, today: Long, lastVisits: Map<String, Long>, asked: Map<String, Long>): List<PastOuting> =
        outings.filter { outing ->
            outing.dateEpochDay in today - DAYS until today &&
                asked[outing.id] != outing.dateEpochDay &&
                (lastVisits[outing.restaurantId] ?: Long.MIN_VALUE) < outing.dateEpochDay
        }.distinctBy { it.restaurantId to it.dateEpochDay }
}
