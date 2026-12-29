package app.ajimi.data.restaurant

import app.ajimi.data.RestaurantLists
import app.ajimi.data.linkChanges
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.data.local.VisitPersonEntity
import app.ajimi.ui.restaurant.listed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PersonLinksTest {

    private fun link(person: String, deletedAt: Long? = null) =
        VisitPersonEntity(VisitPersonEntity.idFor("v1", person), "v1", person, deletedAt)

    @Test
    fun `people of a visit are added, removed and restored`() {
        val existing = listOf(link("julie"), link("paul"), link("zoe", deletedAt = 5))
        val changes = linkChanges("v1", existing, setOf("julie", "zoe", "max"), now = 10)
        val byPerson = changes.associate { (_, after) -> after.personId to after }
        assertEquals(setOf("zoe", "max", "paul"), byPerson.keys)
        assertNull(byPerson.getValue("zoe").deletedAt)
        assertNull(byPerson.getValue("max").deletedAt)
        assertEquals(10L, byPerson.getValue("paul").deletedAt)
        assertEquals("v1:max", byPerson.getValue("max").id)
    }

    @Test
    fun `nothing changes when the people are the same`() {
        assertEquals(emptyList(), linkChanges("v1", listOf(link("julie")), setOf("julie"), now = 10))
    }

    @Test
    fun `the tried list can be filtered by person`() {
        fun s(id: String) = RestaurantSummary(RestaurantEntity(id, name = id), 1, null, null)
        val lists = RestaurantLists(toTry = listOf(s("t")), tried = listOf(s("a"), s("b")))
        assertEquals(listOf("b"), listed(lists, true, setOf("b")).map { it.restaurant.id })
        assertEquals(listOf("t"), listed(lists, false, setOf("b")).map { it.restaurant.id })
        assertEquals(lists.tried, listed(lists, true, null))
    }
}
