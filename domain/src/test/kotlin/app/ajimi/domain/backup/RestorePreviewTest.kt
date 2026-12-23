package app.ajimi.domain.backup

import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.InMemoryJournalPersistence
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** L'aperçu d'une restauration compte comme elle, sans rien écrire (AJI-123). */
class RestorePreviewTest {
    private val now = 1_000_000L
    private val store = InMemoryJournalPersistence()
    private val real = JournalApplier(store, "nb", now = { now })

    private fun entry(at: Long, id: String, vararg fields: Pair<String, Any?>, type: String = EntityType.RESTAURANT.wire) = JournalEntry(
        UuidV7.generate(),
        "nb",
        "m",
        Hlc(at, 0, "m").encode(),
        JournalEntry.SCHEMA_VERSION,
        type,
        id,
        JsonObject(
            fields.associate { (name, value) ->
                name to when (value) {
                    null -> JsonNull
                    is Number -> JsonPrimitive(value)
                    else -> JsonPrimitive(value.toString())
                }
            },
        ),
    )

    private suspend fun preview(vararg entries: JournalEntry) = RestorePreview(store, "nb") {
        now
    }.apply { entries.forEach { add(it) } }.changes()

    @Test
    fun `each touched element counts once, by what it becomes`() = runTest {
        val known = entry(10, "r1", "name" to "Un")
        listOf(known, entry(10, "r2", "name" to "Deux"), entry(10, "r3", "name" to "Trois", "deletedAt" to 5)).forEach {
            real.apply(it, true)
        }
        val before = store.states.toMap()

        val nothing = preview(
            known,
            entry(5, "r1", "name" to "Plus ancien"),
            entry(20, "r3", "note" to "déjà supprimé"),
            entry(20, "r9", "name" to "Né supprimé", "deletedAt" to 5),
            entry(20, "r1", "name" to "Un"),
            entry(20, "r1", "name" to 3),
        )
        assertEquals(RestoreChanges(0, 0, 0, 0, 0), nothing)
        assertTrue(nothing.onlyAdds)

        val all = preview(
            entry(20, "r4", "name" to "Neuf"),
            entry(21, "r4", "note" to "encore lui"),
            entry(20, "r1", "name" to "Changé"),
            entry(21, "r1", "deletedAt" to 5),
            entry(20, "r3", "deletedAt" to null),
        )
        assertEquals(RestoreChanges(added = 1, changed = 1, deleted = 1, deletedRestaurants = 1, later = 0), all)
        assertFalse(all.onlyAdds)
        assertEquals<Map<*, *>>(before, store.states)
        assertEquals(3, store.entries.size)
    }

    @Test
    fun `what would apply later without asking is announced too`() = runTest {
        val changes = preview(
            entry(now + JournalApplier.MAX_AHEAD_MILLIS + 1, "r1", "deletedAt" to 5),
            entry(20, "x", "a" to "b", type = "zzz"),
            entry(20, "r1", "name" to "Un", "champNeuf" to 1),
        )
        assertEquals(RestoreChanges(added = 1, changed = 0, deleted = 0, deletedRestaurants = 0, later = 3), changes)
        assertFalse(changes.onlyAdds)
    }
}
