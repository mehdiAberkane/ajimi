package app.ajimi.domain.achievement

import app.ajimi.domain.visit.Criterion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AchievementsTest {
    private val visits = listOf(
        AchievementVisit(
            "a",
            "Kintaro",
            "Japonais",
            "Opéra",
            dishes = listOf(AchievementDish("Râmen au porc", mapOf("me" to 10)), AchievementDish("Gyoza", mapOf("zoe" to 2))),
            scores = mapOf("me" to 9, "zoe" to 4),
            criteria = mapOf("me" to Criterion.entries.toSet(), "zoe" to setOf(Criterion.FOOD)),
        ),
        AchievementVisit("a", "Kintaro", "japonais ", "opera", scores = mapOf("me" to 7, "zoe" to 7)),
        AchievementVisit("b", "Ramen Ya", "", "", scores = mapOf("me" to 3)),
    )

    private fun notebook(shared: Boolean = true) = Achievements.notebook(visits, shared).associate { it.trophy to it.value }

    @Test
    fun `the notebook counts visits, places, cuisines, districts and ramen`() {
        val values = notebook()
        assertEquals(3, values[Trophy.VISITS])
        assertEquals(2, values[Trophy.PLACES])
        assertEquals(1, values[Trophy.CUISINES])
        assertEquals(1, values[Trophy.DISTRICTS])
        assertEquals(2, values[Trophy.SPECIALTY])
        assertEquals(2, values[Trophy.RAMEN])
        assertEquals(2, values[Trophy.REGULAR])
        assertEquals(2, values[Trophy.DISHES])
        assertEquals(5, values[Trophy.DISAGREEMENT])
        assertEquals(1, values[Trophy.AGREEMENT])
    }

    @Test
    fun `alone, there is nobody to disagree with`() {
        assertTrue(notebook(shared = false).keys.none { it.shared })
    }

    @Test
    fun `each member has their own`() {
        fun of(id: String) = Achievements.member(visits, id).associate { it.trophy to it.value }
        assertEquals(
            mapOf(Trophy.RATINGS to 3, Trophy.DISH_RATINGS to 1, Trophy.PERFECT to 1, Trophy.HARSH to 1, Trophy.DETAILED to 1),
            of("me"),
        )
        assertEquals(
            mapOf(Trophy.RATINGS to 2, Trophy.DISH_RATINGS to 1, Trophy.PERFECT to 0, Trophy.HARSH to 1, Trophy.DETAILED to 0),
            of("zoe"),
        )
    }

    @Test
    fun `an empty notebook has nothing yet`() {
        assertTrue(
            (Achievements.notebook(emptyList(), true) + Achievements.member(emptyList(), "me")).all {
                it.value == 0 &&
                    it.obtained.isEmpty()
            },
        )
    }

    @Test
    fun `levels are reached one after the other`() {
        assertTrue(Trophy.entries.all { it.levels.isNotEmpty() && it.levels == it.levels.sorted().distinct() })
        assertEquals(listOf(1, 10), Progress(Trophy.VISITS, 10).obtained)
        assertEquals(50, Progress(Trophy.VISITS, 10).next)
        assertNull(Progress(Trophy.VISITS, 1000).next)
    }

    @Test
    fun `the first time, what is already earned is kept silently`() {
        val first = NewAchievements.of(listOf(Progress(Trophy.VISITS, 12)), null)
        assertTrue(first.announce.isEmpty())
        assertEquals(setOf("VISITS:1", "VISITS:10"), first.known)
    }

    @Test
    fun `a new level is announced once, the highest only`() {
        val jump = NewAchievements.of(listOf(Progress(Trophy.VISITS, 50), Progress(Trophy.RAMEN, 1)), setOf("VISITS:1"))
        assertEquals(listOf(Achievement(Trophy.VISITS, 50), Achievement(Trophy.RAMEN, 1)), jump.announce)
        assertTrue(NewAchievements.of(listOf(Progress(Trophy.VISITS, 51)), jump.known).announce.isEmpty())
        // Une visite supprimée puis refaite.
        val lost = NewAchievements.of(listOf(Progress(Trophy.VISITS, 49)), jump.known)
        assertTrue(NewAchievements.of(listOf(Progress(Trophy.VISITS, 50)), lost.known).announce.isEmpty())
    }

    @Test
    fun `an import does not announce everything at once`() {
        val many = Trophy.entries.take(6).map { Progress(it, 1000) }
        val result = NewAchievements.of(many, emptySet())
        assertTrue(result.announce.isEmpty())
        assertTrue("VISITS:250" in result.known)
        assertEquals(5, NewAchievements.of(many.take(5), emptySet()).announce.size)
    }
}
