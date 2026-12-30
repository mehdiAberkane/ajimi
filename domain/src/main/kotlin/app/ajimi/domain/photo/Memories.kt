package app.ajimi.domain.photo

import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.VisitDate
import java.time.YearMonth

/** Une photo de la galerie « Souvenirs » (AJI-159), avec son resto. [visitId] vide : une photo de la fiche, sans visite. */
data class Memory(
    val id: String,
    val sha256: String,
    val visitId: String,
    val restaurantId: String,
    val restaurantName: String,
    /** Le jour de la visite (0, sans date), ou celui où la photo a été rangée sur la fiche. */
    val epochDay: Long,
    /** L'année seule de la visite, quand son jour est inconnu (AJI-175). */
    val year: Int? = null,
)

enum class MemoryOrder { MONTH, RESTAURANT, LIST }

/** Une partie de la galerie : un mois (ou une [year] seule), un resto ou une liste. Rien de tout ça : ce qui n'est rangé nulle part. */
data class MemoryGroup(val key: String, val month: YearMonth?, val name: String?, val photos: List<Memory>, val year: Int? = null)

object Memories {
    /** @param listsOf resto → ses listes (id, nom), rangées. Une photo se montre dans chacune des listes de son resto. */
    fun group(photos: List<Memory>, order: MemoryOrder, listsOf: Map<String, List<Pair<String, String>>> = emptyMap()): List<MemoryGroup> {
        val recentFirst = photos.sortedWith(compareByDescending<Memory> { VisitDate.sortDay(it.epochDay, it.year) }.thenBy { it.visitId })
        return when (order) {
            MemoryOrder.MONTH ->
                recentFirst.groupBy { p ->
                    val month = p.epochDay.takeIf(VisitDate::isKnown)?.let { YearMonth.from(FieldBounds.day(it)) }
                    month to p.year.takeIf { month == null }
                }
                    .map { (date, of) -> MemoryGroup((date.first ?: date.second)?.toString().orEmpty(), date.first, null, of, date.second) }
                    // L'année seule après les mois de cette année-là, et sans date à la fin.
                    .sortedWith(
                        compareByDescending<MemoryGroup> { it.month?.year ?: it.year ?: Int.MIN_VALUE }
                            .thenByDescending { it.month?.monthValue ?: 0 },
                    )
            MemoryOrder.RESTAURANT ->
                recentFirst.groupBy { it.restaurantId }
                    .map { (id, of) -> MemoryGroup(id, null, of.first().restaurantName, of) }
                    .sortedBy { TextKey.of(it.name.orEmpty()) }
            MemoryOrder.LIST -> {
                val byList = recentFirst
                    .flatMap { p -> listsOf[p.restaurantId].orEmpty().ifEmpty { listOf(null) }.map { it to p } }
                    .groupBy({ it.first }, { it.second })
                byList.map { (list, of) -> MemoryGroup(list?.first.orEmpty(), null, list?.second, of) }
                    .sortedWith(compareBy<MemoryGroup> { it.name == null }.thenBy { TextKey.of(it.name.orEmpty()) })
            }
        }
    }

    /** Les photos entre lesquelles on passe du doigt : celles de la même visite, ou de la même fiche. */
    fun together(photos: List<Memory>, of: Memory): List<Memory> =
        photos.filter { it.visitId == of.visitId && it.restaurantId == of.restaurantId }
}
