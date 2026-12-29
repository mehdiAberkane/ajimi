package app.ajimi.domain.tonight

import app.ajimi.domain.hours.Closure
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Criterion
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random

/** Un resto vu par « Où on mange ce soir ? ». */
data class Candidate(
    val id: String,
    val name: String,
    val district: String,
    val cuisine: String,
    val priceLevel: Int?,
    val visitCount: Int,
    val average: Double?,
    /** Les personnes avec qui on y est déjà allés. */
    val personIds: Set<String> = emptySet(),
    /** Horaires lisibles ; `null` s'ils sont inconnus. */
    val hours: OpeningHours? = null,
    /** Moyenne de chaque critère noté. */
    val criteria: Map<Criterion, Double> = emptyMap(),
    /** Ni fermé, ni en travaux. */
    val available: Boolean = true,
    /** Les listes thématiques où il est rangé (AJI-100). */
    val listIds: Set<String> = emptySet(),
    /** Ses jours de fermeture, en cours ou à venir (AJI-97). */
    val closures: List<Closure> = emptyList(),
)

enum class Status {
    ALL,

    /** Jamais testé. */
    TO_TRY,

    /** Testé et bien noté : on sait que ce sera bon. */
    SAFE_BET,
}

data class TonightFilter(
    val districts: Set<String> = emptySet(),
    val cuisines: Set<String> = emptySet(),
    /** Budget maximal (1 à 4) ; un resto sans gamme de prix connue reste proposé. */
    val maxPrice: Int? = null,
    val status: Status = Status.ALL,
    val withPerson: String? = null,
    /** Écarter les restos qu'on sait fermés à cette heure ; ceux sans horaires connus restent proposés. */
    val openNow: Boolean = false,
    /** Critères à bien noter : on demande une qualité connue, un resto jamais noté dessus est donc écarté. */
    val criteria: Set<Criterion> = emptySet(),
    /** Seulement les restos d'une de ces listes thématiques (AJI-100). */
    val lists: Set<String> = emptySet(),
)

object Tonight {
    /** Une « valeur sûre » : au moins cette moyenne sur 10. */
    const val SAFE_BET_AVERAGE = 7.0

    /** Un critère est un point fort à partir de cette moyenne sur 10. */
    const val GOOD_CRITERION_AVERAGE = 7.0

    fun matches(c: Candidate, f: TonightFilter, now: LocalDateTime = LocalDateTime.now()): Boolean =
        matches(c, f, now, keys(f.districts), keys(f.cuisines))

    private fun keys(names: Set<String>): Set<String> = names.map(TextKey::of).toSet()

    /** [districts] et [cuisines] : ceux du filtre, normalisés une fois pour tous les candidats. */
    private fun matches(c: Candidate, f: TonightFilter, now: LocalDateTime, districts: Set<String>, cuisines: Set<String>): Boolean {
        if (!c.available) return false
        // Après minuit, c'est encore la soirée de la veille.
        val evening = TonightVotes.evening(now)
        if (c.closures.any { LocalDate.ofEpochDay(evening) in it }) return false
        if (f.openNow && c.hours != null && !c.hours.isOpen(now)) return false
        if (districts.isNotEmpty() && TextKey.of(c.district) !in districts) return false
        if (cuisines.isNotEmpty() && TextKey.of(c.cuisine) !in cuisines) return false
        if (f.maxPrice != null && c.priceLevel != null && c.priceLevel > f.maxPrice) return false
        if (f.withPerson != null && f.withPerson !in c.personIds) return false
        if (f.lists.isNotEmpty() && f.lists.none { it in c.listIds }) return false
        if (f.criteria.any { (c.criteria[it] ?: 0.0) < GOOD_CRITERION_AVERAGE }) return false
        return when (f.status) {
            Status.ALL -> true
            Status.TO_TRY -> c.visitCount == 0
            Status.SAFE_BET -> c.visitCount > 0 && (c.average ?: 0.0) >= SAFE_BET_AVERAGE
        }
    }

    fun filter(candidates: List<Candidate>, f: TonightFilter, now: LocalDateTime = LocalDateTime.now()): List<Candidate> {
        val districts = keys(f.districts)
        val cuisines = keys(f.cuisines)
        return candidates.filter { matches(it, f, now, districts, cuisines) }
    }

    /** Les valeurs proposées pour un filtre (quartiers, cuisines) : sans doublon ni vide, triées. */
    fun choices(values: List<String>): List<String> = values.filter { it.isNotBlank() }.distinctBy(TextKey::of).sortedBy(TextKey::of)

    /** Un resto au hasard parmi les résultats, si possible différent du précédent. */
    fun pick(results: List<Candidate>, previous: String? = null, random: Random = Random.Default): Candidate? {
        val pool = results.filter { it.id != previous }.ifEmpty { results }
        return pool.randomOrNull(random)
    }
}
