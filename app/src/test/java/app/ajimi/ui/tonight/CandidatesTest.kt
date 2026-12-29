package app.ajimi.ui.tonight

import app.ajimi.data.RestaurantLists
import app.ajimi.data.criteriaByRestaurant
import app.ajimi.data.local.CriterionAverageRow
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantPerson
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.lists.ThemeListMembership
import app.ajimi.domain.visit.Criterion
import kotlin.test.Test
import kotlin.test.assertEquals

class CandidatesTest {
    @Test
    fun `both lists become candidates with their people`() {
        val lists = RestaurantLists(
            toTry = listOf(RestaurantSummary(RestaurantEntity("a", name = "A", cuisine = "Thaï"), 0, null, null)),
            tried = listOf(RestaurantSummary(RestaurantEntity("b", name = "B", priceLevel = 2), 2, 8.0, 3)),
        )
        val criteria = criteriaByRestaurant(
            listOf(CriterionAverageRow("b", "visit-calm", 7.5), CriterionAverageRow("b", "visit-parking", 9.0)),
        )
        val result = candidates(lists, listOf(RestaurantPerson("b", "julie"), RestaurantPerson("b", "paul")), criteria)
        // Un critère inconnu de cette version est ignoré.
        assertEquals(mapOf(Criterion.CALM to 7.5), result[1].criteria)
        assertEquals(emptyMap(), result[0].criteria)
        assertEquals(listOf("a", "b"), result.map { it.id })
        assertEquals(setOf("julie", "paul"), result[1].personIds)
        assertEquals(8.0, result[1].average)
        assertEquals("Thaï", result[0].cuisine)
    }

    @Test
    fun `a candidate knows its theme lists`() {
        val lists =
            RestaurantLists(toTry = listOf(RestaurantSummary(RestaurantEntity("a", name = "A"), 0, null, null)), tried = emptyList())
        val themes = mapOf("a" to listOf(ThemeListMembership("a", "list:tokyo", "Tokyo"), ThemeListMembership("a", "list:anniv", "Anniv")))
        assertEquals(setOf("list:tokyo", "list:anniv"), candidates(lists, emptyList(), themes = themes).single().listIds)
    }
}
