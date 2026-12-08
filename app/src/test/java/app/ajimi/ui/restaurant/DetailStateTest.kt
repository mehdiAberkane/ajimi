package app.ajimi.ui.restaurant

import app.ajimi.data.dishesWithRatings
import app.ajimi.data.local.DishEntity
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
    fun `dishes carry each member's score and are summarized`() {
        val visits = listOf(VisitEntity("v1", "r1", dateEpochDay = 1))
        val dishes = listOf(DishEntity("d1", "v1", "Pad thaï"), DishEntity("d2", "v1", "Curry"))
        val ratings = listOf(
            RatingEntity("dish:d1:me", RatingEntity.TARGET_DISH, "d1", "me", 8),
            RatingEntity("dish:d1:sarah", RatingEntity.TARGET_DISH, "d1", "sarah", 6),
        )
        val loaded = assertIs<RestaurantDetailState.Loaded>(
            detailState(
                RestaurantEntity("r1", name = "Lu"),
                visitsWithRatings(visits, emptyList()),
                listOf(MemberEntity("sarah", "Sarah")),
                me = "me",
                dishes = dishesWithRatings(dishes, ratings),
            ),
        )
        val padThai = loaded.visits.single().dishes.first()
        assertEquals(8, padThai.myScore)
        assertEquals(listOf(MemberScore("Sarah", 6)), padThai.others)
        assertEquals(7.0, padThai.average)
        assertEquals(listOf("Pad thaï", "Curry"), loaded.tastedDishes.map { it.name })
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
