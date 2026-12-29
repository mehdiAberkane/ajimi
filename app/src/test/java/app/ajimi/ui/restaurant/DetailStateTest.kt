package app.ajimi.ui.restaurant

import app.ajimi.data.dishesWithRatings
import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.local.VisitPersonName
import app.ajimi.data.visitsWithRatings
import app.ajimi.domain.visit.Criterion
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
    fun `criteria show mine and the members' average, without touching the score`() {
        fun criterion(target: String, visit: String, member: String, score: Int) =
            RatingEntity(RatingEntity.idFor(target, visit, member), target, visit, member, score)
        val visits = listOf(VisitEntity("v1", "r1", dateEpochDay = 1), VisitEntity("v2", "r1", dateEpochDay = 2))
        val criteria = listOf(
            criterion("visit-calm", "v1", "me", 9),
            criterion("visit-calm", "v1", "sarah", 6),
            criterion("visit-food", "v1", "sarah", 8),
            criterion("visit-calm", "v2", "sarah", 3),
            // Un critère d'une version plus récente, et une note hors bornes.
            criterion("visit-parking", "v1", "me", 2),
            criterion("visit-service", "v1", "me", 0),
        )
        val loaded = assertIs<RestaurantDetailState.Loaded>(
            detailState(RestaurantEntity("r1"), visitsWithRatings(visits, listOf(rating("v1", "me", 5)), criteria), emptyList(), me = "me"),
        )
        val v1 = loaded.visits.first()
        assertEquals(mapOf(Criterion.CALM to 9), v1.myCriteria)
        assertEquals(mapOf(Criterion.FOOD to 8.0, Criterion.CALM to 7.5), v1.criteria)
        assertEquals(mapOf(Criterion.FOOD to 8.0, Criterion.CALM to 6.0), loaded.criteria)
        assertEquals(5.0, loaded.average)
    }

    @Test
    fun `a deleted restaurant is gone`() {
        assertEquals(RestaurantDetailState.Gone, detailState(null, emptyList(), emptyList(), "me"))
    }

    @Test
    fun `dates round-trip through the picker`() {
        assertEquals(20_000L, utcMillisToEpochDay(epochDayToUtcMillis(20_000L)))
    }

    /** AJI-102 */
    @Test
    fun `a visit says who invited, else what each one paid`() {
        val visits = listOf(
            VisitEntity("mine", "r1", pricePaidCents = 5_000, partySize = 2, invitedBy = "me"),
            VisitEntity("member", "r1", pricePaidCents = 5_000, partySize = 2, invitedBy = "sam"),
            VisitEntity("person", "r1", invitedBy = "person:zoe"),
            VisitEntity("gone", "r1", invitedBy = "person:partie"),
            VisitEntity("shared", "r1", pricePaidCents = 5_000, partySize = 4),
            VisitEntity("before", "r1", pricePaidCents = 5_000),
        )
        val loaded = assertIs<RestaurantDetailState.Loaded>(
            detailState(
                RestaurantEntity("r1", name = "Lu"),
                visitsWithRatings(visits, emptyList()),
                listOf(MemberEntity("me", "Alex"), MemberEntity("sam", "Sam")),
                me = "me",
                people = listOf(VisitPersonName("person", "person:zoe", "Zoé")),
            ),
        )
        assertEquals(
            listOf(
                VisitInviter("Alex", mine = true),
                VisitInviter("Sam", mine = false),
                VisitInviter("Zoé", mine = false),
                VisitInviter("", mine = false),
                null,
                null,
            ),
            loaded.visits.map { it.inviter },
        )
        assertEquals(listOf(null, null, null, null, 1_250L, null), loaded.visits.map { it.share })
    }
}
