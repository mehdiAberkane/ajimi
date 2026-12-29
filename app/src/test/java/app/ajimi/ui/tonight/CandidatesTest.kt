package app.ajimi.ui.tonight

import app.ajimi.data.RestaurantLists
import app.ajimi.data.criteriaByRestaurant
import app.ajimi.data.local.CriterionAverageRow
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantPerson
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.lists.ThemeListMembership
import app.ajimi.domain.tonight.TonightFilter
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
    fun `with a vegetarian guest, only the places marked for them are left`() {
        fun place(id: String, vararg diets: String) =
            RestaurantSummary(RestaurantEntity(id, name = id, diets = diets.toList()), 0, null, null)
        val all = candidates(
            RestaurantLists(toTry = listOf(place("inconnu"), place("végé", "vegetarian"), place("végan", "vegan")), tried = emptyList()),
            emptyList(),
        )
        val people = listOf(
            PersonSummary("julie", "Julie", 0, listOf("vegetarian")),
            PersonSummary("marc", "Marc", 1, listOf("gluten_free")),
            PersonSummary("zoe", "Zoé", 1),
        )
        fun state(vararg guests: String) = tonightState(all, Around(radiusKm = null), TonightFilter(guests = guests.toSet()), people)
        assertEquals(3, state().results.size)
        assertEquals(listOf("julie", "marc"), state().guests.map { it.id })
        assertEquals(listOf("végé", "végan"), state("julie").results.map { it.id })
        assertEquals(1, state("julie").unmarked)
        assertEquals(0, state("julie", "marc").results.size)
        // Une personne supprimée ou sans régime n'écarte rien.
        assertEquals(3, state("partie", "zoe").results.size)
    }

    @Test
    fun `a candidate knows its theme lists`() {
        val lists =
            RestaurantLists(toTry = listOf(RestaurantSummary(RestaurantEntity("a", name = "A"), 0, null, null)), tried = emptyList())
        val themes = mapOf("a" to listOf(ThemeListMembership("a", "list:tokyo", "Tokyo"), ThemeListMembership("a", "list:anniv", "Anniv")))
        assertEquals(setOf("list:tokyo", "list:anniv"), candidates(lists, emptyList(), themes = themes).single().listIds)
    }
}
