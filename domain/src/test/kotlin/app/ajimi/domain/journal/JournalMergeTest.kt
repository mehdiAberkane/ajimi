package app.ajimi.domain.journal

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JournalMergeTest {

    private fun entry(id: String, hlc: Hlc, fields: JsonObject) = JournalEntry(
        id = id,
        notebookId = "nb",
        authorId = hlc.node,
        hlc = hlc.encode(),
        schemaVersion = JournalEntry.SCHEMA_VERSION,
        entityType = EntityType.RESTAURANT.wire,
        entityId = "r1",
        fields = fields,
    )

    private fun replay(entries: List<JournalEntry>): Pair<JsonObject?, Map<String, String>> {
        var state: JsonObject? = null
        var clocks = emptyMap<String, String>()
        entries.forEach { e ->
            val result = JournalMerge.merge(state, clocks, e)
            state = result.state
            clocks = result.clocks
        }
        return state to clocks
    }

    private val create = entry(
        "e1",
        Hlc(1_000, 0, "a"),
        buildJsonObject {
            put("name", "Chez Lu")
            put("cuisine", "Thaï")
            put("deletedAt", JsonNull)
        },
    )
    private val renameByA = entry("e2", Hlc(2_000, 0, "a"), buildJsonObject { put("name", "Chez Lulu") })
    private val cuisineByB = entry("e3", Hlc(2_000, 0, "b"), buildJsonObject { put("cuisine", "Laotien") })
    private val renameByBLater = entry("e4", Hlc(3_000, 0, "b"), buildJsonObject { put("name", "Lulu") })
    private val deleteByA = entry("e5", Hlc(4_000, 0, "a"), buildJsonObject { put("deletedAt", 4_000L) })

    @Test
    fun `last writer wins field by field`() {
        val (state, _) = replay(listOf(create, renameByA, cuisineByB))
        assertEquals(JsonPrimitive("Chez Lulu"), state!!["name"])
        assertEquals(JsonPrimitive("Laotien"), state["cuisine"])
        assertEquals(JsonPrimitive("r1"), state["id"])
    }

    @Test
    fun `an older change never overwrites a newer one`() {
        val (state, _) = replay(listOf(create, renameByBLater, renameByA))
        assertEquals(JsonPrimitive("Lulu"), state!!["name"])
    }

    @Test
    fun `every order of arrival gives the same notebook`() {
        val all = listOf(create, renameByA, cuisineByB, renameByBLater, deleteByA)
        val expected = replay(all)
        permutations(all).forEach { order -> assertEquals(expected, replay(order)) }
    }

    @Test
    fun `applying the same entry twice changes nothing`() {
        val first = JournalMerge.merge(null, emptyMap(), create)
        val second = JournalMerge.merge(first.state, first.clocks, create)
        assertTrue(first.changed)
        assertFalse(second.changed)
        assertEquals(first.state, second.state)
    }

    @Test
    fun `a deletion is a soft delete field`() {
        val (state, _) = replay(listOf(create, deleteByA))
        assertEquals(JsonPrimitive(4_000L), state!!["deletedAt"])
        assertEquals(JsonPrimitive("Chez Lu"), state["name"])
    }

    @Test
    fun `the id field of an entry cannot rename the entity`() {
        val hijack = entry("e6", Hlc(9_000, 0, "b"), buildJsonObject { put("id", "r2") })
        val (state, _) = replay(listOf(create, hijack))
        assertEquals(JsonPrimitive("r1"), state!!["id"])
    }

    private fun <T> permutations(items: List<T>): List<List<T>> = if (items.size <= 1) {
        listOf(items)
    } else {
        items.flatMap { head -> permutations(items - head).map { listOf(head) + it } }
    }
}
