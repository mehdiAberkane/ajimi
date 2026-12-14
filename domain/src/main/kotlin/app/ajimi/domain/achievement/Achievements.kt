package app.ajimi.domain.achievement

import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Criterion

/** Un plat d'une visite. [scores] : id du membre → note de 1 à 10. */
data class AchievementDish(val name: String, val scores: Map<String, Int> = emptyMap())

/** Une visite vue par les succès. */
data class AchievementVisit(
    val restaurantId: String,
    val restaurantName: String = "",
    val cuisine: String = "",
    val district: String = "",
    val dishes: List<AchievementDish> = emptyList(),
    val scores: Map<String, Int> = emptyMap(),
    /** Les critères notés par chaque membre. */
    val criteria: Map<String, Set<Criterion>> = emptyMap(),
)

/**
 * Une famille de succès et ses paliers, du plus facile au plus dur. Le nom sert à se souvenir, sur ce
 * téléphone, des succès déjà annoncés : le changer les ferait annoncer de nouveau.
 */
enum class Trophy(vararg levels: Int, val shared: Boolean = false) {
    // Pour tout le carnet.
    VISITS(1, 10, 50, 100, 250, 500, 1000),
    PLACES(5, 25, 50, 100, 250, 500, 1000),
    CUISINES(3, 5, 10, 20),
    DISTRICTS(3, 5, 10, 20),
    SPECIALTY(5, 10, 25, 50),
    RAMEN(1, 10, 25),
    REGULAR(3, 5, 10),
    DISHES(10, 50, 100, 250),
    DISAGREEMENT(3, 5, 7, shared = true),
    AGREEMENT(1, 10, 25, shared = true),

    // Pour un membre.
    RATINGS(1, 10, 50, 100),
    DISH_RATINGS(1, 10, 50, 100),
    PERFECT(1, 5, 20),
    HARSH(1, 5, 20),
    DETAILED(1, 10, 25),
    ;

    val levels: List<Int> = levels.toList()
}

/** Où on en est d'une famille : [value] visites, restos, points… */
data class Progress(val trophy: Trophy, val value: Int) {
    val obtained: List<Int> get() = trophy.levels.filter { value >= it }

    /** Le palier suivant, ou `null` si tous sont atteints. */
    val next: Int? get() = trophy.levels.firstOrNull { value < it }
}

/** Les succès, calculés à partir des visites du carnet : rien n'est enregistré ni synchronisé. */
object Achievements {
    const val HARSH_MAX = 3

    /** @param shared plusieurs membres : les succès qui comparent leurs notes ont un sens. */
    fun notebook(visits: List<AchievementVisit>, shared: Boolean): List<Progress> {
        val gaps = visits.map { it.scores.values }.filter { it.size >= 2 }.map { it.max() - it.min() }
        return listOfNotNull(
            Progress(Trophy.VISITS, visits.size),
            Progress(Trophy.PLACES, visits.distinctBy { it.restaurantId }.size),
            Progress(Trophy.CUISINES, countBy(visits) { it.cuisine }.size),
            Progress(Trophy.DISTRICTS, countBy(visits) { it.district }.size),
            Progress(Trophy.SPECIALTY, countBy(visits) { it.cuisine }.values.maxOrNull() ?: 0),
            Progress(Trophy.RAMEN, visits.count(::isRamen)),
            Progress(Trophy.REGULAR, visits.groupingBy { it.restaurantId }.eachCount().values.maxOrNull() ?: 0),
            Progress(Trophy.DISHES, visits.sumOf { it.dishes.size }),
            Progress(Trophy.DISAGREEMENT, gaps.maxOrNull() ?: 0),
            Progress(Trophy.AGREEMENT, gaps.count { it == 0 }),
        ).filter { shared || !it.trophy.shared }
    }

    fun member(visits: List<AchievementVisit>, memberId: String): List<Progress> {
        val visitScores = visits.mapNotNull { it.scores[memberId] }
        val dishScores = visits.flatMap { it.dishes }.mapNotNull { it.scores[memberId] }
        val all = visitScores + dishScores
        return listOf(
            Progress(Trophy.RATINGS, visitScores.size),
            Progress(Trophy.DISH_RATINGS, dishScores.size),
            Progress(Trophy.PERFECT, all.count { it == 10 }),
            Progress(Trophy.HARSH, all.count { it <= HARSH_MAX }),
            Progress(Trophy.DETAILED, visits.count { it.criteria[memberId]?.size == Criterion.entries.size }),
        )
    }

    private fun countBy(visits: List<AchievementVisit>, text: (AchievementVisit) -> String): Map<String, Int> =
        visits.map { TextKey.of(text(it)) }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount()

    private fun isRamen(visit: AchievementVisit): Boolean =
        (listOf(visit.cuisine, visit.restaurantName) + visit.dishes.map { it.name }).any { "ramen" in TextKey.of(it) }
}

/** Un succès précis : une famille et un de ses paliers. */
data class Achievement(val trophy: Trophy, val level: Int) {
    val key: String get() = "${trophy.name}:$level"
}

/** Ce qu'il faut annoncer, et ce dont il faut se souvenir. */
data class Announcement(val announce: List<Achievement>, val known: Set<String>)

object NewAchievements {
    /** Au-delà, ce n'est pas un repas mais un import, une restauration ou une première synchro : pas d'annonce. */
    const val MOST_AT_ONCE = 5

    /**
     * @param known les succès déjà vus par ce téléphone ; `null` la première fois, où tout est retenu sans annonce.
     * Un succès perdu (visite supprimée) puis retrouvé n'est pas annoncé deux fois.
     */
    fun of(progress: List<Progress>, known: Set<String>?): Announcement {
        val obtained = progress.flatMap { p -> p.obtained.map { Achievement(p.trophy, it) } }
        val keys = known.orEmpty() + obtained.map { it.key }
        if (known == null) return Announcement(emptyList(), keys)
        // Un seul par famille : le plus haut palier.
        val fresh = obtained.filter { it.key !in known }.groupBy { it.trophy }.values.map { list -> list.maxBy { it.level } }
        return Announcement(fresh.takeIf { it.size <= MOST_AT_ONCE }.orEmpty(), keys)
    }
}
