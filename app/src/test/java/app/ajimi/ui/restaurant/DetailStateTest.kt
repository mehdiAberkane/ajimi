package app.ajimi.ui.restaurant

import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.visitsWithRatings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DetailStateTest {

    private fun rating(visit: String, member: String, score: Int) =
        RatingEntity(RatingEntity.idFor(RatingEntity.TARGET_VISIT, visit, member), RatingEntity.TARGET_VISIT, visit, member, score)

    @Test
    fun `each visit shows my score, the other one and their average`() {
        val visits = listOf(VisitEntity("v2", "r1", dateEpochDay = 2), VisitEntity("v1", "r1", dateEpochDay = 1))
        val ratings = listOf(rating("v2", "me", 9), rating("v2", "sarah", 6), rating("v1", "sarah", 8), rating("v1", "me", 0))
        val state = detailState(
            RestaurantEntity("r1", name = "Lu"),
            visitsWithRatings(visits, ratings),
            listOf(MemberEntity("me", "Mehdi"), MemberEntity("sarah", "Sarah")),
            me = "me",
        )
        val loaded = assertIs<RestaurantDetailState.Loaded>(state)
        val v2 = loaded.visits[0]
        assertEquals(9, v2.myScore)
        assertEquals(listOf(MemberScore("Sarah", 6)), v2.others)
        assertEquals(7.5, v2.average)
        // Une note hors de 1..10 est ignorée.
        assertEquals(null, loaded.visits[1].myScore)
        assertEquals(23.0 / 3, loaded.average)
    }

    @Test
    fun `a deleted restaurant is gone`() {
        assertEquals(RestaurantDetailState.Gone, detailState(null, emptyList(), emptyList(), "me"))
    }

    @Test
    fun `dates round-trip through the picker`() {
        assertEquals(20_000L, utcMillisToEpochDay(epochDayToUtcMillis(20_000L)))
    }
}
