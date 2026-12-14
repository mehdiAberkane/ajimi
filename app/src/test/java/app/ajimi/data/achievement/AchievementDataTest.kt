package app.ajimi.data.achievement

import app.ajimi.data.local.AchievementDishRow
import app.ajimi.data.local.AchievementVisitRow
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.domain.achievement.AchievementDish
import app.ajimi.domain.achievement.Trophy
import app.ajimi.domain.visit.Criterion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AchievementDataTest {
    private fun rating(type: String, target: String, member: String, score: Int) =
        RatingEntity(RatingEntity.idFor(type, target, member), type, target, member, score)

    private val visits = achievementVisits(
        listOf(AchievementVisitRow("v1", "r", "Kintaro", "Japonais", "Opéra")),
        listOf(AchievementDishRow("d1", "v1", "Ramen"), AchievementDishRow("d2", "supprimée", "Gyoza")),
        listOf(
            rating("visit", "v1", "me", 9),
            rating("visit", "v1", "zoe", 4),
            rating("visit-food", "v1", "me", 8),
            rating("visit-futur", "v1", "me", 8),
            rating("dish", "d1", "zoe", 10),
            rating("visit", "supprimée", "me", 10),
        ),
    )

    @Test
    fun `ratings go to their visit, dish and criterion`() {
        val visit = visits.single()
        assertEquals(mapOf("me" to 9, "zoe" to 4), visit.scores)
        assertEquals(listOf(AchievementDish("Ramen", mapOf("zoe" to 10))), visit.dishes)
        assertEquals(mapOf("me" to setOf(Criterion.FOOD)), visit.criteria)
    }

    @Test
    fun `members are split between me and the others`() {
        val result = notebookProgress(visits, listOf(MemberEntity("me", "Alex"), MemberEntity("zoe", "Zoé")), "me")
        assertEquals("Alex", result.me?.name)
        assertEquals(listOf("Zoé"), result.others.map { it.name })
        assertEquals(1, result.others.single().progress.first { it.trophy == Trophy.PERFECT }.value)
        assertTrue(result.notebook.any { it.trophy == Trophy.DISAGREEMENT && it.value == 5 })
    }

    @Test
    fun `alone or without a notebook`() {
        val alone = notebookProgress(visits, listOf(MemberEntity("me", "Alex")), "me")
        assertTrue(alone.notebook.none { it.trophy.shared })
        assertNull(notebookProgress(visits, emptyList(), null).me)
    }
}
