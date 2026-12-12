package app.ajimi.domain.visit

/**
 * Ce qu'un membre peut noter en plus de sa note sur 10, pour une visite (AJI-61). Facultatif, et sans effet
 * sur la moyenne du resto. Ambiance et calme sont séparés : un bar animé peut plaire sans qu'on s'y entende.
 *
 * [target] est le type de cible de la note dans le journal : il ne doit jamais changer. Une version de
 * l'app qui ne connaît pas un critère garde la note sans l'afficher.
 */
enum class Criterion(val target: String) {
    FOOD("visit-food"),
    SERVICE("visit-service"),
    MOOD("visit-mood"),
    CALM("visit-calm"),
    VALUE("visit-value"),
    ;

    companion object {
        fun of(target: String): Criterion? = entries.firstOrNull { it.target == target }

        /** La moyenne de chaque critère noté au moins une fois, dans l'ordre d'affichage. */
        fun averages(scores: List<Pair<Criterion, Int>>): Map<Criterion, Double> {
            val byCriterion = scores.groupBy({ it.first }, { it.second })
            return entries.mapNotNull { c -> Score.average(byCriterion[c].orEmpty())?.let { c to it } }.toMap()
        }
    }
}
