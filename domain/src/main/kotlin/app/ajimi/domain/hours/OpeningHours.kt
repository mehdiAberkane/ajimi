package app.ajimi.domain.hours

import java.time.DayOfWeek
import java.time.LocalDateTime

/** Une plage d'ouverture en minutes depuis minuit ; [end] dépasse 1440 quand on ferme après minuit. */
data class TimeRange(val start: Int, val end: Int) {
    fun format(): String = "${hhmm(start)}-${hhmm(end)}"

    private fun hhmm(minutes: Int): String {
        val m = minutes % (24 * 60)
        return "%02d:%02d".format(m / 60, m % 60)
    }
}

/** Les horaires d'une semaine : jours sans plage = fermé. */
data class OpeningHours(val week: Map<DayOfWeek, List<TimeRange>>) {

    /** Ouvert à [at] ? Compte aussi les plages de la veille qui passent minuit. */
    fun isOpen(at: LocalDateTime): Boolean {
        val minute = at.hour * 60 + at.minute
        val today = week[at.dayOfWeek].orEmpty()
        val yesterday = week[at.dayOfWeek.minus(1)].orEmpty()
        return today.any { minute >= it.start && minute < it.end } ||
            yesterday.any { it.end > DAY && minute + DAY < it.end }
    }

    /** Au format OpenStreetMap, jours de mêmes horaires regroupés : « Mo-Fr 12:00-14:30,19:00-22:30; Sa 19:00-23:00 ». */
    fun toOsm(): String {
        if (DayOfWeek.entries.all { week[it] == listOf(TimeRange(0, DAY)) }) return "24/7"
        val rules = mutableListOf<String>()
        var i = 0
        val days = DayOfWeek.entries
        while (i < days.size) {
            val ranges = week[days[i]].orEmpty()
            var j = i
            while (j + 1 < days.size && week[days[j + 1]].orEmpty() == ranges) j++
            if (ranges.isNotEmpty()) {
                val span = if (i == j) {
                    OSM_DAYS[i]
                } else if (j == i + 1) {
                    "${OSM_DAYS[i]},${OSM_DAYS[j]}"
                } else {
                    "${OSM_DAYS[i]}-${OSM_DAYS[j]}"
                }
                rules += "$span ${ranges.joinToString(",") { it.format() }}"
            }
            i = j + 1
        }
        return rules.joinToString("; ").ifEmpty { "off" }
    }

    companion object {
        const val MAX_LENGTH = 200
        private const val DAY = 24 * 60
        private val OSM_DAYS = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
        private val FR_DAYS = listOf("lu", "ma", "me", "je", "ve", "sa", "di")
        private val time = Regex("^(\\d{1,2})(?:[:h](\\d{2})?)?$")

        /**
         * Lit des horaires au format OpenStreetMap `opening_hours` (un sous-ensemble : jours, plages,
         * `off`, `24/7`), en acceptant aussi les jours en français (« Lu-Ve 12h-14h30 »).
         * Une règle plus loin remplace les jours qu'elle cite, comme dans OSM.
         * @return `null` si le texte est vide ou utilise ce qu'on ne sait pas lire (jours fériés, mois…).
         */
        fun parse(text: String): OpeningHours? {
            val clean = text.trim().replace(Regex("\\s*([,;-])\\s*"), "$1").replace(Regex("\\s+"), " ")
            if (clean.isEmpty() || clean.length > MAX_LENGTH || clean.any(Char::isISOControl)) return null
            if (clean == "24/7") return OpeningHours(DayOfWeek.entries.associateWith { listOf(TimeRange(0, DAY)) })
            val week = DayOfWeek.entries.associateWith { emptyList<TimeRange>() }.toMutableMap()
            for (rule in clean.split(';').map(String::trim).filter(String::isNotEmpty)) {
                val (days, rest) = splitDays(rule) ?: return null
                val ranges = when (rest.lowercase()) {
                    "off", "closed", "fermé", "ferme" -> emptyList()
                    "24/7", "00:00-24:00" -> listOf(TimeRange(0, DAY))
                    else -> rest.split(',').map { parseRange(it.trim()) ?: return null }
                }
                days.forEach { week[it] = ranges.sortedBy(TimeRange::start) }
            }
            return OpeningHours(week)
        }

        /** Les jours en tête de règle (tous si absents) et le reste. */
        private fun splitDays(rule: String): Pair<Set<DayOfWeek>, String>? {
            val first = rule.substringBefore(' ')
            val rest = rule.substringAfter(' ', "").trim()
            val days =
                parseDays(first) ?: return if (first.firstOrNull()?.isDigit() == true || first.lowercase() in setOf("off", "closed")) {
                    DayOfWeek.entries.toSet() to rule.trim()
                } else {
                    null
                }
            return days to rest
        }

        private fun parseDays(text: String): Set<DayOfWeek>? {
            val result = mutableSetOf<DayOfWeek>()
            for (part in text.split(',')) {
                val bounds = part.split('-')
                if (bounds.size !in 1..2) return null
                val from = day(bounds[0]) ?: return null
                val to = day(bounds.last()) ?: return null
                var d = from
                while (true) {
                    result += d
                    if (d == to) break
                    d = d.plus(1)
                }
            }
            return result
        }

        private fun day(token: String): DayOfWeek? {
            val t = token.trim().lowercase().removeSuffix(".")
            val i = OSM_DAYS.indexOfFirst { it.lowercase() == t }.takeIf { it >= 0 } ?: FR_DAYS.indexOf(t.take(2)).takeIf {
                it >= 0 && t.length <= 8 && FR_NAMES[it].startsWith(t)
            } ?: return null
            return DayOfWeek.entries[i]
        }

        private val FR_NAMES = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

        private fun parseRange(text: String): TimeRange? {
            val parts = text.split('-')
            if (parts.size != 2) return null
            val start = minutes(parts[0].trim()) ?: return null
            var end = minutes(parts[1].trim()) ?: return null
            if (start >= DAY) return null
            if (end <= start) end += DAY
            if (end > 2 * DAY) return null
            return TimeRange(start, end)
        }

        private fun minutes(text: String): Int? {
            val m = time.matchEntire(text) ?: return null
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].ifEmpty { "0" }.toInt()
            if (h > 24 || min > 59 || (h == 24 && min != 0)) return null
            return h * 60 + min
        }
    }
}
