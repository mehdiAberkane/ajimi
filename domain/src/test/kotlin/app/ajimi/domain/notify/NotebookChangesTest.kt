package app.ajimi.domain.notify

import app.ajimi.domain.journal.JournalEntry
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotebookChangesTest {
    private var n = 0
    private val jsonNull = Any()

    private fun entry(type: String, id: String, author: String = "you", vararg fields: Pair<String, Any>) = JournalEntry(
        id = "e${n++}",
        notebookId = "nb",
        authorId = author,
        hlc = "0",
        schemaVersion = 1,
        entityType = type,
        entityId = id,
        fields = buildJsonObject {
            fields.forEach { (k, v) ->
                when (v) {
                    is Number -> put(k, JsonPrimitive(v))
                    jsonNull -> put(k, JsonNull)
                    else -> put(k, v.toString())
                }
            }
        },
    )

    @Test
    fun `a restaurant written with all its fields is added, one written in part is changed`() {
        val changes = NotebookChanges.of(
            listOf(
                entry("restaurant", "r1", "you", "name" to "Takara", "createdAt" to 1, "deletedAt" to jsonNull),
                entry("restaurant", "r2", "you", "cuisine" to "Thaï", "note" to "bon"),
                entry("restaurant", "r1", "you", "cuisine" to "Japonais"),
            ),
            me = "me",
        )
        assertEquals(listOf("r1"), changes.added)
        assertEquals(listOf("r2"), changes.changed)
        assertEquals(listOf("you"), changes.authors)
    }

    @Test
    fun `a new visit changes its restaurant`() {
        val changes = NotebookChanges.of(
            listOf(entry("visit", "v1", "them", "restaurantId" to "r3", "createdAt" to 1), entry("visit", "v1", "them", "note" to "bon")),
            me = "me",
        )
        assertEquals(listOf("r3"), changes.changed)
    }

    @Test
    fun `my own changes, deletions and other entities do not count`() {
        val changes = NotebookChanges.of(
            listOf(
                entry("restaurant", "r1", "me", "name" to "A", "createdAt" to 1),
                entry("restaurant", "r2", "you", "deletedAt" to 5),
                entry("rating", "x", "you", "score" to 8),
                entry("person", "p", "you", "name" to "Julie", "createdAt" to 1),
            ),
            me = "me",
        )
        assertTrue(changes.isEmpty)
        assertTrue(changes.authors.isEmpty())
    }

    @Test
    fun `renaming a cuisine does not announce every restaurant that has it`() {
        val changes = NotebookChanges.of(
            listOf(
                entry("cuisine", "cuisine:nippon", "you", "name" to "Nippon", "createdAt" to 1),
                entry("restaurant", "r1", "you", "cuisine" to "Nippon"),
                entry("restaurant", "r2", "you", "cuisine" to "Nippon"),
            ),
            me = "me",
        )
        assertTrue(changes.isEmpty)
    }

    @Test
    fun `a single restaurant can be opened, several cannot`() {
        val added = entry("restaurant", "r1", "you", "name" to "Takara", "createdAt" to 1)
        val visit = entry("visit", "v1", "you", "restaurantId" to "r1", "createdAt" to 1)
        val other = entry("restaurant", "r2", "you", "note" to "bon")
        assertEquals("r1", NotebookChanges.of(listOf(added, visit), "me").onlyRestaurant)
        assertEquals(null, NotebookChanges.of(listOf(added, other), "me").onlyRestaurant)
        assertEquals(null, NotebookChanges.of(emptyList(), "me").onlyRestaurant)
    }
}
