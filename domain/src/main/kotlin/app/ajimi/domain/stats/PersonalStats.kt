package app.ajimi.domain.stats

import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitDate
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** Une visite vue par les statistiques. */
data class StatVisit(
    val restaurantId: String,
    val restaurantName: String,
    val cuisine: String,
    val dateEpochDay: Long,
    val pricePaidCents: Long?,
    /** Id du membre → note de 1 à 10. */
    val scores: Map<String, Int>,
    /** Combien à table (AJI-162) ; `null` si on ne sait pas. */
    val party: Int? = null,
    /** L'année seule, quand le jour est inconnu (AJI-175). */
    val year: Int? = null,
)

/** Le budget d'un mois : total payé et nombre de visites (dont celles avec un prix). */
data class MonthBudget(val month: YearMonth, val totalCents: Long, val visits: Int, val pricedVisits: Int)

/** Un resto du carnet, avec ou sans visite. */
data class StatRestaurant(val id: String, val name: String, val cuisine: String)

/** Une cuisine : ses restos au carnet (dont testés) et ses visites. */
data class CuisineCount(val cuisine: String, val restaurants: Int, val tried: Int, val visits: Int)

/** Un resto où l'on revient : nombre de visites. */
data class Regular(val restaurantId: String, val name: String, val visits: Int)

/** Vue d'ensemble du carnet. */
data class Overview(
    val restaurants: Int,
    val toTry: Int,
    val tried: Int,
    val visits: Int,
    /** Moyenne de toutes les notes de visites, tous membres ; `null` sans note. */
    val averageScore: Double?,
    /** Moyenne de mes notes ; `null` si je n'ai rien noté. */
    val myAverageScore: Double?,
    val ratings: Int,
    /** Dépense moyenne par visite, sur les visites avec un prix ; `null` sans prix. */
    val averageSpendCents: Long?,
    val totalSpentCents: Long,
    val pricedVisits: Int,
    /** Ce que coûte un repas à chacun, en moyenne (AJI-162) ; `null` sans addition partageable. */
    val averagePerPersonCents: Long? = null,
)

data class TopRestaurant(val restaurantId: String, val name: String, val average: Double, val visits: Int)

/** Un resto où vous n'êtes pas d'accord : ma moyenne, et celle des autres membres réunis. */
data class Disagreement(val restaurantId: String, val name: String, val mine: Double, val theirs: Double) {
    val gap: Double get() = abs(mine - theirs)
}

data class PersonalStats(
    val overview: Overview,
    val totalVisits: Int,
    val thisMonth: MonthBudget,
    val lastMonth: MonthBudget,
    val cuisines: List<CuisineCount>,
    val top: List<TopRestaurant>,
    /** Restos notés par moi et par au moins un autre membre. */
    val sharedRestaurants: Int,
    /** Écart moyen entre vos moyennes sur ces restos ; `null` s'il n'y en a pas. */
    val averageGap: Double?,
    val disagreements: List<Disagreement>,
    /** Nombre de notes données pour chaque valeur, de 1 (index 0) à 10. */
    val scoreSpread: List<Int>,
    val regulars: List<Regular>,
) {
    /** Ni resto ni visite : rien à montrer. */
    val isEmpty: Boolean get() = totalVisits == 0 && overview.restaurants == 0
}

object PersonalStatsCalculator {
    const val TOP_SIZE = 10
    const val CUISINES_SIZE = 8
    const val REGULARS_SIZE = 5
    const val DISAGREEMENTS_SIZE = 3

    /** Écart minimal pour parler de désaccord. */
    const val DISAGREEMENT_GAP = 2.0

    /**
     * @param me le membre de ce téléphone. Ses notes sont comparées à celles de tous les autres membres
     * réunis, qu'ils soient un ou quarante ; seul dans le carnet, pas de comparaison.
     * Les visites sans jour (importées, année seule) comptent partout sauf dans le budget du mois.
     * [restaurants] : tous les restos du carnet, testés ou non ; un resto d'une visite absent de la
     * liste compte quand même.
     */
    fun compute(visits: List<StatVisit>, me: String?, today: LocalDate, restaurants: List<StatRestaurant> = emptyList()): PersonalStats {
        val month = YearMonth.from(today)
        val byRestaurant = visits.groupBy { it.restaurantId }

        val top = byRestaurant.values.mapNotNull { group ->
            val average = Score.average(group.flatMap { it.scores.values }) ?: return@mapNotNull null
            TopRestaurant(group.first().restaurantId, group.first().restaurantName, average, group.size)
        }.let { Ranking.byAverage(it, TopRestaurant::average, TopRestaurant::name) }.take(TOP_SIZE)

        val visitedIds = byRestaurant.keys
        // Les restos du carnet, plus ceux d'une visite qui manqueraient à la liste.
        val known = restaurants.associateBy { it.id }
        val allRestaurants = known +
            (byRestaurant - known.keys)
                .mapValues { (id, group) -> StatRestaurant(id, group.first().restaurantName, group.first().cuisine) }

        val cuisines = allRestaurants.values.filter { it.cuisine.isNotBlank() }
            .groupBy { TextKey.of(it.cuisine) }.values
            .map { group ->
                CuisineCount(
                    cuisine = group.first().cuisine,
                    restaurants = group.size,
                    tried = group.count { it.id in visitedIds },
                    visits = group.sumOf { byRestaurant[it.id]?.size ?: 0 },
                )
            }
            .sortedWith(
                compareByDescending<CuisineCount> {
                    it.restaurants
                }.thenByDescending { it.visits }.thenBy { TextKey.of(it.cuisine) },
            )
            .take(CUISINES_SIZE)

        val allScores = visits.flatMap { it.scores.values }.filter { it in 1..10 }
        val priced = visits.mapNotNull { it.pricePaidCents }
        val tried = allRestaurants.keys.count { it in visitedIds }
        val overview = Overview(
            restaurants = allRestaurants.size,
            toTry = allRestaurants.size - tried,
            tried = tried,
            visits = visits.size,
            averageScore = Score.average(allScores),
            myAverageScore = me?.let { m -> Score.average(visits.mapNotNull { it.scores[m] }) },
            ratings = allScores.size,
            averageSpendCents = priced.takeIf { it.isNotEmpty() }?.let { Math.round(it.average()) },
            totalSpentCents = priced.sum(),
            pricedVisits = priced.size,
            averagePerPersonCents = perPerson(visits),
        )
        val regulars = byRestaurant.values.filter { it.size >= 2 }
            .map { Regular(it.first().restaurantId, it.first().restaurantName, it.size) }
            .sortedWith(compareByDescending<Regular> { it.visits }.thenBy { TextKey.of(it.name) })
            .take(REGULARS_SIZE)

        val compared = if (me == null) {
            emptyList()
        } else {
            byRestaurant.values.mapNotNull { group ->
                val mine = Score.average(group.mapNotNull { it.scores[me] }) ?: return@mapNotNull null
                val theirs = Score.average(group.flatMap { visit -> visit.scores.filterKeys { it != me }.values })
                    ?: return@mapNotNull null
                Disagreement(group.first().restaurantId, group.first().restaurantName, mine, theirs)
            }
        }

        return PersonalStats(
            overview = overview,
            totalVisits = visits.size,
            thisMonth = budget(visits, month),
            lastMonth = budget(visits, month.minusMonths(1)),
            cuisines = cuisines,
            top = top,
            sharedRestaurants = compared.size,
            averageGap = compared.takeIf { it.isNotEmpty() }?.map { it.gap }?.average(),
            disagreements = compared.filter { it.gap >= DISAGREEMENT_GAP }
                .sortedWith(compareByDescending<Disagreement> { it.gap }.thenBy { TextKey.of(it.name) })
                .take(DISAGREEMENTS_SIZE),
            scoreSpread = (1..10).map { value -> allScores.count { it == value } },
            regulars = regulars,
        )
    }

    /** Le total des additions divisé par tous les couverts : une grande tablée pèse autant que ses convives. */
    private fun perPerson(visits: List<StatVisit>): Long? {
        val shared = visits.filter { it.pricePaidCents != null && (it.party ?: 0) > 0 }
        val covers = shared.sumOf { it.party ?: 0 }
        return if (covers == 0) null else Math.round(shared.sumOf { it.pricePaidCents ?: 0 }.toDouble() / covers)
    }

    private fun budget(visits: List<StatVisit>, month: YearMonth): MonthBudget {
        val inMonth = visits.filter {
            VisitDate.isKnown(it.dateEpochDay) && YearMonth.from(FieldBounds.day(it.dateEpochDay)) == month
        }
        val priced = inMonth.mapNotNull { it.pricePaidCents }
        return MonthBudget(month, priced.sum(), inMonth.size, priced.size)
    }
}
