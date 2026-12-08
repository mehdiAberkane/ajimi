package app.ajimi.domain.journal

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Un carnet en mémoire : la même logique que Room, sans Android. */
class InMemoryJournalPersistence : JournalPersistence {
    val states = mutableMapOf<Pair<EntityType, String>, JsonObject>()
    val clocks = mutableMapOf<Pair<EntityType, String>, Map<String, String>>()
    val entries = linkedMapOf<String, Triple<JournalEntry, Boolean, Boolean>>()
    var rejectState: (JsonObject) -> Boolean = { false }

    override suspend fun <R> transaction(block: suspend () -> R): R = block()
    override suspend fun hasEntry(id: String) = id in entries
    override suspend fun loadState(type: EntityType, id: String) = states[type to id]
    override suspend fun loadClocks(type: EntityType, id: String) = clocks[type to id].orEmpty()
    override suspend fun saveState(type: EntityType, id: String, state: JsonObject): Boolean {
        if (rejectState(state)) return false
        states[type to id] = state
        return true
    }
    override suspend fun saveClocks(type: EntityType, id: String, clocks: Map<String, String>) {
        this.clocks[type to id] = clocks
    }
    override suspend fun recordEntry(entry: JournalEntry, pushed: Boolean, applied: Boolean) {
        entries[entry.id] = Triple(entry, pushed, applied)
    }
}

class JournalApplierTest {

    private fun phone(member: String, store: InMemoryJournalPersistence, wall: () -> Long): JournalWriter {
        val applier = JournalApplier(store, "nb")
        return JournalWriter(applier, HlcClock(member, wall), "nb", member)
    }

    @Test
    fun `two phones replaying each other's journal end with the same notebook`() = runTest {
        val storeA = InMemoryJournalPersistence()
        val storeB = InMemoryJournalPersistence()
        var wall = 1_000L
        val a = phone("member-a", storeA) { wall }
        val b = phone("member-b", storeB) { wall }

        val e1 = a.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Chez Lu"); put("cuisine", "Thaï") })
        wall = 2_000
        val e2 = b.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("cuisine", "Laotien") })
        wall = 3_000
        val e3 = a.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("name", "Lulu") })

        val applierA = JournalApplier(storeA, "nb")
        val applierB = JournalApplier(storeB, "nb")
        assertEquals(ApplyOutcome.APPLIED, applierA.apply(e2, fromRemote = true))
        listOf(e3, e1).forEach { assertEquals(ApplyOutcome.APPLIED, applierB.apply(it, fromRemote = true)) }

        assertEquals(storeA.states, storeB.states)
        val r1 = storeA.states[EntityType.RESTAURANT to "r1"]!!
        assertEquals(JsonPrimitive("Lulu"), r1["name"])
        assertEquals(JsonPrimitive("Laotien"), r1["cuisine"])
    }

    @Test
    fun `local entries wait to be pushed, remote ones do not`() = runTest {
        val store = InMemoryJournalPersistence()
        val entry = phone("member-a", store) { 1_000L }.write(EntityType.PERSON, "p1", buildJsonObject { put("name", "Sarah") })
        assertFalse(store.entries.getValue(entry.id).second)

        val other = InMemoryJournalPersistence()
        JournalApplier(other, "nb").apply(entry, fromRemote = true)
        assertTrue(other.entries.getValue(entry.id).second)
    }

    @Test
    fun `an entry received twice is ignored the second time`() = runTest {
        val store = InMemoryJournalPersistence()
        val entry = phone("member-a", InMemoryJournalPersistence()) { 1_000L }
            .write(EntityType.PERSON, "p1", buildJsonObject { put("name", "Sarah") })
        val applier = JournalApplier(store, "nb")
        assertEquals(ApplyOutcome.APPLIED, applier.apply(entry, fromRemote = true))
        assertEquals(ApplyOutcome.DUPLICATE, applier.apply(entry, fromRemote = true))
    }

    @Test
    fun `entries from a newer app version are kept for later`() = runTest {
        val store = InMemoryJournalPersistence()
        val applier = JournalApplier(store, "nb")
        val base = JournalEntry(
            id = UuidV7.generate(), notebookId = "nb", authorId = "member-b",
            hlc = Hlc(1_000, 0, "member-b").encode(), schemaVersion = 1,
            entityType = "restaurant", entityId = "r1", fields = buildJsonObject { put("name", "X") },
        )
        assertEquals(ApplyOutcome.DEFERRED, applier.apply(base.copy(schemaVersion = 2), fromRemote = true))
        assertEquals(ApplyOutcome.DEFERRED, applier.apply(base.copy(id = UuidV7.generate(), entityType = "wine"), true))
        assertTrue(store.states.isEmpty())
        assertTrue(store.entries.values.none { it.third })
    }

    @Test
    fun `malformed or foreign entries are rejected`() = runTest {
        val store = InMemoryJournalPersistence()
        val applier = JournalApplier(store, "nb")
        val good = JournalEntry(
            id = UuidV7.generate(), notebookId = "nb", authorId = "member-b",
            hlc = Hlc(1_000, 0, "member-b").encode(), schemaVersion = 1,
            entityType = "restaurant", entityId = "r1", fields = buildJsonObject { put("name", "X") },
        )
        val bad = listOf(
            good.copy(notebookId = "autre-carnet"),
            good.copy(id = "pas-un-uuid"),
            good.copy(hlc = "n'importe quoi"),
            good.copy(authorId = "member-a"),
            good.copy(entityId = ""),
            good.copy(fields = JsonObject(emptyMap())),
        )
        bad.forEach { assertEquals(ApplyOutcome.REJECTED, applier.apply(it, fromRemote = true), it.toString()) }
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun `a state that does not fit the model is rejected and nothing is recorded`() = runTest {
        val store = InMemoryJournalPersistence().apply { rejectState = { true } }
        val writer = phone("member-a", store) { 1_000L }
        assertFailsWith<IllegalStateException> {
            writer.write(EntityType.RESTAURANT, "r1", buildJsonObject { put("priceLevel", "cher") })
        }
        assertTrue(store.entries.isEmpty())
    }
}
