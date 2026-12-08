package app.ajimi.domain.journal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Le stockage dont le journal a besoin ; implémenté par Room dans l'app, en mémoire dans les tests. */
interface JournalPersistence {
    suspend fun <R> transaction(block: suspend () -> R): R
    suspend fun hasEntry(id: String): Boolean
    suspend fun loadState(type: EntityType, id: String): JsonObject?
    suspend fun loadClocks(type: EntityType, id: String): Map<String, String>

    /** Enregistre l'état fusionné ; faux s'il ne correspond pas au modèle (champ de mauvais type…). */
    suspend fun saveState(type: EntityType, id: String, state: JsonObject): Boolean
    suspend fun saveClocks(type: EntityType, id: String, clocks: Map<String, String>)

    /**
     * Garde l'entrée dans le journal local.
     * @param pushed vrai si elle vient de l'autre membre ou a déjà été envoyée.
     * @param applied faux si elle attend une version plus récente de l'app pour être appliquée.
     */
    suspend fun recordEntry(entry: JournalEntry, pushed: Boolean, applied: Boolean)
}

enum class ApplyOutcome {
    /** Appliquée (ou sans effet, si un changement plus récent l'emportait déjà). */
    APPLIED,

    /** Déjà reçue : rien à faire. */
    DUPLICATE,

    /** Gardée sans être appliquée : elle vient d'une version plus récente de l'app. */
    DEFERRED,

    /** Refusée : mal formée, d'un autre carnet, ou incompatible avec le modèle. */
    REJECTED,
}

/**
 * Applique les entrées du journal, qu'elles viennent de ce téléphone ou de l'autre membre :
 * les deux passent par le même chemin, ce qui garantit que rejouer le journal redonne le même carnet.
 */
class JournalApplier(private val persistence: JournalPersistence, private val notebookId: String) {

    suspend fun apply(entry: JournalEntry, fromRemote: Boolean): ApplyOutcome = persistence.transaction {
        when {
            !isWellFormed(entry) -> ApplyOutcome.REJECTED
            persistence.hasEntry(entry.id) -> ApplyOutcome.DUPLICATE
            entry.schemaVersion > JournalEntry.SCHEMA_VERSION || EntityType.fromWire(entry.entityType) == null -> {
                persistence.recordEntry(entry, pushed = fromRemote, applied = false)
                ApplyOutcome.DEFERRED
            }
            else -> applyKnown(entry, EntityType.fromWire(entry.entityType)!!, fromRemote)
        }
    }

    private suspend fun applyKnown(entry: JournalEntry, type: EntityType, fromRemote: Boolean): ApplyOutcome {
        val result = JournalMerge.merge(
            persistence.loadState(type, entry.entityId),
            persistence.loadClocks(type, entry.entityId),
            entry,
        )
        if (result.changed) {
            if (!persistence.saveState(type, entry.entityId, result.state)) return ApplyOutcome.REJECTED
            persistence.saveClocks(type, entry.entityId, result.clocks)
        }
        persistence.recordEntry(entry, pushed = fromRemote, applied = true)
        return ApplyOutcome.APPLIED
    }

    private fun isWellFormed(entry: JournalEntry): Boolean =
        entry.notebookId == notebookId &&
            UuidV7.isValid(entry.id) &&
            entry.entityId.isNotBlank() && entry.entityId.length <= MAX_ID_LENGTH &&
            entry.schemaVersion >= 1 &&
            Hlc.parse(entry.hlc)?.node == entry.authorId &&
            entry.fields.isNotEmpty() &&
            hasSaneFields(entry.fields) &&
            respectsOwnership(entry)

    /**
     * Le dossier de synchro peut être modifié de l'extérieur : on ne garde que des champs de la forme
     * attendue (valeurs simples ou listes de valeurs simples), bornés en nombre et en taille.
     */
    private fun hasSaneFields(fields: JsonObject): Boolean =
        fields.size <= MAX_FIELDS && fields.all { (name, value) ->
            name.length <= MAX_FIELD_NAME && fieldName.matches(name) && when (value) {
                is JsonPrimitive -> isSane(value)
                is JsonArray -> value.size <= MAX_LIST_SIZE && value.all { it is JsonPrimitive && isSane(it) }
                else -> false
            }
        }

    private fun isSane(value: JsonPrimitive) = value.content.length <= MAX_TEXT_LENGTH

    /**
     * Chacun ne modifie que ce qui est à lui : son nom de membre et ses propres notes.
     * L'id d'une note se termine par l'id de son membre (voir RatingEntity.idFor).
     */
    private fun respectsOwnership(entry: JournalEntry): Boolean = when (EntityType.fromWire(entry.entityType)) {
        EntityType.MEMBER -> entry.entityId == entry.authorId
        EntityType.RATING -> entry.entityId.endsWith(":" + entry.authorId) &&
            (entry.fields[FIELD_MEMBER_ID] as? JsonPrimitive)?.content.let { it == null || it == entry.authorId }
        else -> true
    }

    companion object {
        const val MAX_ID_LENGTH = 200
        const val MAX_FIELDS = 50
        const val MAX_FIELD_NAME = 64
        const val MAX_TEXT_LENGTH = 10_000
        const val MAX_LIST_SIZE = 100
        private const val FIELD_MEMBER_ID = "memberId"
        private val fieldName = Regex("^[A-Za-z][A-Za-z0-9_]*$")
    }
}

/** Écrit les changements de ce téléphone : une entrée datée par l'horloge, signée par le membre. */
class JournalWriter(
    private val applier: JournalApplier,
    private val clock: HlcClock,
    private val notebookId: String,
    private val memberId: String,
    private val newId: () -> String = { UuidV7.generate() },
) {
    suspend fun write(type: EntityType, entityId: String, fields: JsonObject): JournalEntry {
        val entry = JournalEntry(
            id = newId(),
            notebookId = notebookId,
            authorId = memberId,
            hlc = clock.now().encode(),
            schemaVersion = JournalEntry.SCHEMA_VERSION,
            entityType = type.wire,
            entityId = entityId,
            fields = fields,
        )
        val outcome = applier.apply(entry, fromRemote = false)
        check(outcome == ApplyOutcome.APPLIED) { "Changement local refusé : $outcome" }
        return entry
    }
}
