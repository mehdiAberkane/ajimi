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
}
