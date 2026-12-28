package app.ajimi.domain.backup

import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.DeferredSize
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.JournalPersistence
import app.ajimi.domain.journal.applyReceived
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * Ce qu'une restauration ferait au carnet, en nombre d'éléments (restos, visites, plats, notes…).
 * @param deletedRestaurants parmi [deleted].
 * @param later des changements que l'app ne sait pas encore lire, ou datés dans le futur : ils s'appliqueraient plus tard.
 */
data class RestoreChanges(val added: Int, val changed: Int, val deleted: Int, val deletedRestaurants: Int, val later: Int) {
    /** Rien de ce qui est là n'est touché : inutile de demander. */
    val onlyAdds: Boolean get() = changed == 0 && deleted == 0 && later == 0
}

/**
 * Une répétition de la restauration (AJI-123) : les mêmes règles que la vraie, sur une copie en mémoire de ce qui serait
 * touché. Rien n'est écrit dans le carnet.
 */
class RestorePreview(notebook: JournalPersistence, notebookId: String, now: () -> Long = System::currentTimeMillis) {
    private val copy = Copy(notebook)
    private val applier = JournalApplier(copy, notebookId, now = now)
    private var later = 0

    suspend fun add(entry: JournalEntry) {
        if (applier.applyReceived(entry, fromRemote = false) != ApplyOutcome.REJECTED && entry.id in copy.waiting) later++
    }

    fun changes(): RestoreChanges {
        var added = 0
        var changed = 0
        var deleted = 0
        var deletedRestaurants = 0
        for ((key, after) in copy.states) {
            val before = copy.before[key]
            when {
                before == null -> if (!after.isDeleted()) added++
                before == after -> Unit
                after.isDeleted() -> if (!before.isDeleted()) {
                    deleted++
                    if (key.first == EntityType.RESTAURANT) deletedRestaurants++
                }
                else -> changed++
            }
        }
        return RestoreChanges(added, changed, deleted, deletedRestaurants, later)
    }

    private fun JsonObject.isDeleted() = get("deletedAt").let { it != null && it != JsonNull }

    /** Lit le carnet, et garde pour elle ce qu'on y écrit. */
    private class Copy(private val notebook: JournalPersistence) : JournalPersistence {
        val before = mutableMapOf<Pair<EntityType, String>, JsonObject?>()
        val states = mutableMapOf<Pair<EntityType, String>, JsonObject>()
        val waiting = mutableSetOf<String>()
        private val clocks = mutableMapOf<Pair<EntityType, String>, Map<String, String>>()
        private val entries = mutableSetOf<String>()

        override suspend fun <R> transaction(block: suspend () -> R): R = block()
        override suspend fun hasEntry(id: String) = id in entries || notebook.hasEntry(id)

        override suspend fun loadState(type: EntityType, id: String): JsonObject? {
            val key = type to id
            if (key !in before) before[key] = notebook.loadState(type, id)
            return states[key] ?: before[key]
        }

        override suspend fun loadClocks(type: EntityType, id: String) = clocks[type to id] ?: notebook.loadClocks(type, id)

        /** Une égalité entre deux entrées de la sauvegarde n'est pas départagée ici : elle ne change pas les nombres. */
        override suspend fun entriesAt(type: EntityType, id: String, hlc: String) = notebook.entriesAt(type, id, hlc)

        override suspend fun saveState(type: EntityType, id: String, state: JsonObject): Boolean {
            states[type to id] = state
            return true
        }

        override suspend fun saveClocks(type: EntityType, id: String, clocks: Map<String, String>) {
            this.clocks[type to id] = clocks
        }

        override suspend fun recordEntry(entry: JournalEntry, pushed: Boolean, applied: Boolean) {
            entries += entry.id
            if (!applied) waiting += entry.id
        }

        override suspend fun markApplied(id: String) = Unit
        override suspend fun deferredBy(authorId: String): DeferredSize = notebook.deferredBy(authorId)
    }
}
