package app.ajimi.data.restaurant

import app.ajimi.data.RestaurantLists
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RestaurantDataTest {

    private fun summary(name: String, visits: Int, average: Double?) =
        RestaurantSummary(RestaurantEntity(id = name, name = name), visits, average, null)

    @Test
    fun `a restaurant moves to tried with its first visit`() {
        val lists = RestaurantLists.from(
            listOf(summary("Lu", 0, null), summary("Bo", 2, 6.0), summary("Ki", 1, 9.0), summary("Za", 1, null)),
        )
        assertEquals(listOf("Lu"), lists.toTry.map { it.restaurant.name })
        assertEquals(listOf("Ki", "Bo", "Za"), lists.tried.map { it.restaurant.name })
    }

    @Test
    fun `only changed fields are written`() {
        val before = RestaurantEntity(id = "r1", name = "Lu", cuisine = "Thaï", tags = listOf("a"))
        val after = before.copy(cuisine = "Laotien", tags = listOf("a", "b"))
        val changed = NotebookSession.changedFields(before, after, RestaurantEntity.serializer())
        assertEquals(setOf("cuisine", "tags"), changed.keys)
        assertEquals(JsonPrimitive("Laotien"), changed["cuisine"])
        assertTrue(NotebookSession.changedFields(before, before, RestaurantEntity.serializer()).isEmpty())
    }

    @Test
    fun `a new entity writes every field but its id`() {
        val entity = RestaurantEntity(id = "r1", name = "Lu")
        val fields = NotebookSession.changedFields(null, entity, RestaurantEntity.serializer())
        assertTrue("id" !in fields)
        assertEquals(JsonNull, fields["deletedAt"])
        assertEquals(JsonPrimitive("Lu"), fields["name"])
    }
}
