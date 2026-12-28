package app.ajimi.domain.journal

import kotlinx.serialization.json.JsonObject

/** Un carnet en mémoire : la même logique que Room, sans Android. */
class InMemoryJournalPersistence : JournalPersistence {
    val states = mutableMapOf<Pair<EntityType, String>, JsonObject>()
    val clocks = mutableMapOf<Pair<EntityType, String>, Map<String, String>>()
    val entries = linkedMapOf<String, Triple<JournalEntry, Boolean, Boolean>>()
    var rejectState: (JsonObject) -> Boolean = { false }

    var transactions = 0
        private set
    private var depth = 0

    /** Comme une transaction SQLite : une exception défait tout ce qui a été écrit depuis la plus externe. */
    override suspend fun <R> transaction(block: suspend () -> R): R {
        if (depth == 0) transactions++
        val saved = if (depth == 0) Triple(states.toMap(), clocks.toMap(), LinkedHashMap(entries)) else null
        depth++
        try {
            return block()
        } catch (e: Throwable) {
            saved?.let { (s, c, e2) ->
                states.clear()
                states.putAll(s)
                clocks.clear()
                clocks.putAll(c)
                entries.clear()
                entries.putAll(e2)
            }
            throw e
        } finally {
            depth--
        }
    }
    override suspend fun hasEntry(id: String) = id in entries
    override suspend fun loadState(type: EntityType, id: String) = states[type to id]
    override suspend fun loadClocks(type: EntityType, id: String) = clocks[type to id].orEmpty()
    override suspend fun entriesAt(type: EntityType, id: String, hlc: String) =
        entries.values.map { it.first }.filter { it.entityType == type.wire && it.entityId == id && it.hlc == hlc }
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

    override suspend fun markApplied(id: String) {
        entries[id]?.let { entries[id] = it.copy(third = true) }
    }

    override suspend fun deferredBy(authorId: String): DeferredSize {
        val kept = entries.values.filter { !it.third && it.first.authorId == authorId }
        return DeferredSize(kept.size, kept.sumOf { it.first.fields.toString().length.toLong() })
    }

    /** Les entrées locales pas encore envoyées, dans l'ordre de l'horloge. */
    fun pending(): List<JournalEntry> = entries.values.filter { !it.second }.map { it.first }.sortedBy { it.hlc }

    fun markPushed(ids: Collection<String>) {
        ids.forEach { id -> entries[id]?.let { entries[id] = it.copy(second = true) } }
    }
}
