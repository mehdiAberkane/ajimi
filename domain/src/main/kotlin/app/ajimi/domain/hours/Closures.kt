package app.ajimi.domain.hours

import java.time.LocalDate

/** Des jours de fermeture d'un resto (AJI-97), congés ou fermeture exceptionnelle : de [first] à [last] compris. */
data class Closure(val first: LocalDate, val last: LocalDate) {
    operator fun contains(day: LocalDate) = day in first..last

    /** « 2027-08-01/2027-08-15 » : ce qui est gardé dans la fiche. */
    val wire: String get() = "$first/$last"
}

/** Les fermetures d'une fiche, gardées en texte comme les tags. Une période passée ne compte plus. */
object Closures {
    const val MAX_COUNT = 20
    const val WIRE_LENGTH = 21
    val wirePattern = Regex("^\\d{4}-\\d{2}-\\d{2}/\\d{4}-\\d{2}-\\d{2}$")

    /** Les périodes lisibles, de la plus proche à la plus lointaine ; le reste est ignoré. */
    fun parse(wires: List<String>): List<Closure> = wires.mapNotNull(::read).distinct().sortedWith(compareBy({ it.first }, { it.last }))

    private fun read(wire: String): Closure? {
        if (!wirePattern.matches(wire)) return null
        val (first, last) = wire.split('/').map { runCatching { LocalDate.parse(it) }.getOrNull() ?: return null }
        return if (last < first) null else Closure(first, last)
    }

    /** Ce qu'une fiche peut garder : périodes lisibles, celles qui se touchent réunies, les plus proches d'abord. */
    fun clean(wires: List<String>): List<String> = parse(wires).fold(emptyList<Closure>()) { all, next ->
        val before = all.lastOrNull()
        if (before != null && next.first <= before.last.plusDays(1)) {
            all.dropLast(1) + before.copy(last = maxOf(before.last, next.last))
        } else {
            all + next
        }
    }.take(MAX_COUNT).map(Closure::wire)

    /** Ajoute une période, et oublie celles qui sont passées. */
    fun add(wires: List<String>, closure: Closure, today: LocalDate): List<String> =
        clean((upcoming(wires, today) + closure).map(Closure::wire))

    /** En cours ou à venir. */
    fun upcoming(wires: List<String>, today: LocalDate): List<Closure> = parse(wires).filter { it.last >= today }

    /** Celle de ce jour ; `null` si le resto n'est pas en congés. Deux périodes qui se chevauchent : la plus longue. */
    fun on(wires: List<String>, day: LocalDate): Closure? = parse(wires).filter { day in it }.maxByOrNull { it.last }
}
