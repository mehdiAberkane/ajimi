package app.ajimi.domain.restaurant

import app.ajimi.domain.text.TextKey

/**
 * L'ordre des « Testés » : la meilleure moyenne d'abord, les restos sans note ensuite,
 * puis par nom à égalité, accents et casse ignorés comme dans le tri « Nom ».
 */
object Ranking {
    fun <T> byAverage(items: List<T>, average: (T) -> Double?, name: (T) -> String): List<T> = items
        // La clé du nom coûte cher : une fois par resto, pas à chaque comparaison.
        .map { Triple(it, average(it), TextKey.of(name(it))) }
        .sortedWith(compareBy<Triple<T, Double?, String>> { it.second == null }.thenByDescending { it.second ?: 0.0 }.thenBy { it.third })
        .map { it.first }

    /** Une moyenne sur 10 affichée avec une décimale au plus : 7.5 → « 7,5 », 8.0 → « 8 ». */
    fun format(average: Double): String {
        val tenths = Math.round(average * 10)
        return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10},${tenths % 10}"
    }
}
