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
    fun `an entry kept for later is applied once the app knows its type`() = runTest {
        val store = InMemoryJournalPersistence()
        val entry = JournalEntry(
            id = UuidV7.generate(), notebookId = "nb", authorId = "member-b",
            hlc = Hlc(1_000, 0, "member-b").encode(), schemaVersion = 1,
            entityType = "person", entityId = "p1", fields = buildJsonObject { put("name", "Sarah") },
        )
        // Une ancienne version qui ne connaît pas encore les personnes la garde pour plus tard…
        val old = JournalApplier(store, "nb") { wire -> EntityType.fromWire(wire)?.takeIf { it != EntityType.PERSON } }
        assertEquals(ApplyOutcome.DEFERRED, old.apply(entry, fromRemote = true))
        assertEquals(ApplyOutcome.DEFERRED, old.replay(entry))
        assertTrue(store.states.isEmpty())

        // …la version à jour l'applique, une seule fois.
        val updated = JournalApplier(store, "nb")
        assertEquals(ApplyOutcome.APPLIED, updated.replay(entry))
        assertEquals(JsonPrimitive("Sarah"), store.states[EntityType.PERSON to "p1"]!!["name"])
        assertTrue(store.entries.getValue(entry.id).third)
        assertEquals(ApplyOutcome.DUPLICATE, updated.apply(entry, fromRemote = true))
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

    /** Une entrée reçue de [author], comme si elle venait du dossier de synchro. */
    private fun remote(author: String, type: EntityType, entityId: String, fields: JsonObject) = JournalEntry(
        id = UuidV7.generate(),
        notebookId = "nb",
        authorId = author,
        hlc = Hlc(1_000, 0, author).encode(),
        schemaVersion = JournalEntry.SCHEMA_VERSION,
        entityType = type.wire,
        entityId = entityId,
        fields = fields,
    )

    @Test
    fun `fields of an unexpected shape or size are rejected`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        fun outcome(fields: JsonObject) = remote("member-b", EntityType.RESTAURANT, "r1", fields)
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(buildJsonObject { put("name", "x".repeat(10_001)) }), true))
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(buildJsonObject { put("name", buildJsonObject { put("a", 1) }) }), true))
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(buildJsonObject { put("../name", "x") }), true))
        val tooManyTags = buildJsonObject { put("tags", kotlinx.serialization.json.JsonArray(List(101) { JsonPrimitive("t") })) }
        assertEquals(ApplyOutcome.REJECTED, applier.apply(outcome(tooManyTags), true))
        val tags = buildJsonObject { put("tags", kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive("terrasse")))) }
        assertEquals(ApplyOutcome.APPLIED, applier.apply(outcome(tags), true))
    }

    @Test
    fun `a member cannot change the other member's name or scores`() = runTest {
        val applier = JournalApplier(InMemoryJournalPersistence(), "nb")
        val renameOther = remote("member-b", EntityType.MEMBER, "member-a", buildJsonObject { put("name", "Pirate") })
        assertEquals(ApplyOutcome.REJECTED, applier.apply(renameOther, true))
        val rateForOther = remote("member-b", EntityType.RATING, "visit:v1:member-a", buildJsonObject { put("score", 1) })
        assertEquals(ApplyOutcome.REJECTED, applier.apply(rateForOther, true))
        val disguised = remote(
            "member-b", EntityType.RATING, "visit:v1:member-b",
            buildJsonObject { put("memberId", "member-a"); put("score", 1) },
        )
        assertEquals(ApplyOutcome.REJECTED, applier.apply(disguised, true))

        val own = remote("member-b", EntityType.RATING, "visit:v1:member-b", buildJsonObject { put("memberId", "member-b"); put("score", 9) })
        assertEquals(ApplyOutcome.APPLIED, applier.apply(own, true))
        assertEquals(ApplyOutcome.APPLIED, applier.apply(remote("member-b", EntityType.MEMBER, "member-b", buildJsonObject { put("name", "Sarah") }), true))
    }
}
