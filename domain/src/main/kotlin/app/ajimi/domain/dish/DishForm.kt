package app.ajimi.domain.dish

import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Score

data class DishFields(val name: String, val comment: String)

enum class DishError { NAME_REQUIRED, TOO_LONG }

object DishForm {
    const val NAME_MAX = 80
    const val COMMENT_MAX = 200

    sealed interface Result {
        data class Valid(val fields: DishFields) : Result
        data class Invalid(val errors: Set<DishError>) : Result
    }

    fun validate(name: String, comment: String): Result {
        val cleanName = RestaurantForm.line(name)
        val cleanComment = RestaurantForm.line(comment)
        val errors = buildSet {
            if (cleanName.isEmpty()) add(DishError.NAME_REQUIRED)
            if (cleanName.length > NAME_MAX || cleanComment.length > COMMENT_MAX) add(DishError.TOO_LONG)
        }
        return if (errors.isEmpty()) Result.Valid(DishFields(cleanName, cleanComment)) else Result.Invalid(errors)
    }
}

/** Un plat déjà goûté dans un resto, toutes visites confondues. */
data class TastedDish(val name: String, val times: Int, val average: Double?)

/** Un plat à recommander : sa moyenne et combien de membres l'ont noté. */
data class RecommendedDish(val name: String, val average: Double, val members: Int)

object TastedDishes {
    /**
     * Regroupe les plats de même nom (accents et casse ignorés) : le nom affiché est le plus récent,
     * la moyenne porte sur toutes les notes. Les mieux notés d'abord.
     * @param dishes du plus récent au plus ancien : (nom, notes des membres).
     */
    fun summarize(dishes: List<Pair<String, Collection<Int>>>): List<TastedDish> =
        dishes.groupBy { TextKey.of(it.first) }.values
            .map { group -> TastedDish(group.first().first, group.size, Score.average(group.flatMap { it.second })) }
            .sortedWith(compareBy<TastedDish> { it.average == null }.thenByDescending { it.average ?: 0.0 }.thenBy { TextKey.of(it.name) })

    /** Moyenne minimale d'un plat recommandé. */
    const val RECOMMEND_AVERAGE = 7.0

    /** Note moyenne sous laquelle un membre n'est pas d'accord pour le recommander. */
    const val MEMBER_VETO = 6.0

    /**
     * « Prends le… » : les plats que les membres aiment, toutes visites confondues. Moyenne d'au moins
     * [RECOMMEND_AVERAGE], aucun membre sous [MEMBER_VETO] en moyenne ; ceux notés par plusieurs membres d'abord.
     * @param dishes (nom, note de chaque membre : id du membre → note).
     */
    fun recommend(dishes: List<Pair<String, Map<String, Int>>>, max: Int = 3): List<RecommendedDish> =
        dishes.groupBy { TextKey.of(it.first) }.values.mapNotNull { group ->
            val byMember = group.flatMap { it.second.entries }
                .filter { Score.isValid(it.value) }
                .groupBy({ it.key }, { it.value })
                .mapValues { (_, scores) -> scores.average() }
            val average = Score.average(group.flatMap { it.second.values }) ?: return@mapNotNull null
            if (average < RECOMMEND_AVERAGE || byMember.values.any { it < MEMBER_VETO }) return@mapNotNull null
            RecommendedDish(group.first().first, average, byMember.size)
        }
            .sortedWith(compareByDescending<RecommendedDish> { it.members }.thenByDescending { it.average }.thenBy { TextKey.of(it.name) })
            .take(max)
}
