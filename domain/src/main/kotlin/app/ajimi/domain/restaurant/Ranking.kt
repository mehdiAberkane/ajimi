package app.ajimi.domain.restaurant

/**
 * L'ordre des « Testés » : la meilleure moyenne d'abord, les restos sans note ensuite,
 * puis par nom à égalité.
 */
object Ranking {
    fun <T> byAverage(items: List<T>, average: (T) -> Double?, name: (T) -> String): List<T> =
        items.sortedWith(
            compareBy<T> { average(it) == null }
                .thenByDescending { average(it) ?: 0.0 }
                .thenBy(String.CASE_INSENSITIVE_ORDER, name),
        )

    /** Une moyenne sur 10 affichée avec une décimale au plus : 7.5 → « 7,5 », 8.0 → « 8 ». */
    fun format(average: Double): String {
        val tenths = Math.round(average * 10)
        return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10},${tenths % 10}"
    }
}
