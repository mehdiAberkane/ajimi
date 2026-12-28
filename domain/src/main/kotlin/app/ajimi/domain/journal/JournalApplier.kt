package app.ajimi.domain.journal

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.DateTimeException
import java.util.concurrent.ConcurrentHashMap

/** Le stockage dont le journal a besoin ; implémenté par Room dans l'app, en mémoire dans les tests. */
interface JournalPersistence {
    suspend fun <R> transaction(block: suspend () -> R): R
    suspend fun hasEntry(id: String): Boolean
    suspend fun loadState(type: EntityType, id: String): JsonObject?
    suspend fun loadClocks(type: EntityType, id: String): Map<String, String>

    /** Les entrées du journal local sur cette entité qui portent exactement cette horloge. */
    suspend fun entriesAt(type: EntityType, id: String, hlc: String): List<JournalEntry>

    /** Enregistre l'état fusionné ; faux s'il ne correspond pas au modèle (champ de mauvais type…). */
    suspend fun saveState(type: EntityType, id: String, state: JsonObject): Boolean
    suspend fun saveClocks(type: EntityType, id: String, clocks: Map<String, String>)

    /**
     * Garde l'entrée dans le journal local.
     * @param pushed vrai si elle vient d'un autre membre ou a déjà été envoyée.
     * @param applied faux si elle attend une version plus récente de l'app pour être appliquée, en tout ou en partie.
     */
    suspend fun recordEntry(entry: JournalEntry, pushed: Boolean, applied: Boolean)

    /** Une entrée gardée pour plus tard est réglée : appliquée, ou refusée pour de bon. */
    suspend fun markApplied(id: String)

    /** Ce que les entrées de [authorId] gardées pour plus tard occupent déjà. */
    suspend fun deferredBy(authorId: String): DeferredSize
}

/** Des entrées gardées pour plus tard : combien, et leur volume en caractères. */
data class DeferredSize(val count: Int, val chars: Long)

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
 * Applique les entrées du journal, qu'elles viennent de ce téléphone ou des autres membres :
 * les deux passent par le même chemin, ce qui garantit que rejouer le journal redonne le même carnet.
 */
class JournalApplier(
    private val persistence: JournalPersistence,
    private val notebookId: String,
    /** Les types d'entité que cette version de l'app sait appliquer. */
    private val knownType: (String) -> EntityType? = EntityType::fromWire,
    /** Les champs que cette version de l'app sait enregistrer. */
    private val knownField: (EntityType, String) -> Boolean = FieldBounds::knows,
    /** L'heure de ce téléphone, en millisecondes. */
    private val now: () -> Long = System::currentTimeMillis,
) {

    /** Le même compte que [JournalPersistence.deferredBy], tenu à jour ici pour ne pas le refaire à chaque entrée. */
    private val deferred = ConcurrentHashMap<String, DeferredSize>()

    /** Plusieurs [apply] dans une seule transaction : tout est gardé, ou rien. */
    suspend fun <R> inTransaction(block: suspend () -> R): R = persistence.transaction(block)

    suspend fun apply(entry: JournalEntry, fromRemote: Boolean): ApplyOutcome = persistence.transaction {
        val type = knownType(entry.entityType)
        when {
            !isWellFormed(entry) -> ApplyOutcome.REJECTED
            persistence.hasEntry(entry.id) -> ApplyOutcome.DUPLICATE
            // Datée de plus d'un jour dans le futur : appliquée, elle l'emporterait à vie sur ses champs (AJI-87).
            // Gardée de côté et rejouée à chaque synchro, elle ne prend effet qu'une fois ce jour venu.
            type == null || entry.schemaVersion > JournalEntry.SCHEMA_VERSION || isAhead(entry) -> {
                if (keepForLater(entry, fromRemote)) ApplyOutcome.DEFERRED else ApplyOutcome.REJECTED
            }
            !hasUnknownFields(entry, type) -> if (merge(entry, type)) {
                persistence.recordEntry(entry, pushed = fromRemote, applied = true)
                ApplyOutcome.APPLIED
            } else {
                ApplyOutcome.REJECTED
            }
            else -> applyKnownFields(entry, type, fromRemote)
        }
    }

    /**
     * Rejoue une entrée gardée pour plus tard (DEFERRED), maintenant que l'app a peut-être été mise à jour :
     * par exemple un nouveau type d'entité ajouté par l'autre téléphone, déjà à jour.
     * @return [ApplyOutcome.DEFERRED] si cette version ne sait toujours pas l'appliquer.
     */
    suspend fun replay(entry: JournalEntry): ApplyOutcome = persistence.transaction {
        val type = knownType(entry.entityType)
        when {
            type == null || entry.schemaVersion > JournalEntry.SCHEMA_VERSION || isAhead(entry) -> ApplyOutcome.DEFERRED
            hasUnknownFields(entry, type) -> ApplyOutcome.DEFERRED
            !isWellFormed(entry) || !merge(entry, type) -> {
                settle(entry)
                ApplyOutcome.REJECTED
            }
            else -> {
                settle(entry)
                ApplyOutcome.APPLIED
            }
        }
    }

    private fun hasUnknownFields(entry: JournalEntry, type: EntityType) = entry.fields.keys.any { !knownField(type, it) }

    /**
     * Une entrée d'une version plus récente, avec un champ ajouté depuis (AJI-112) : ce qu'on connaît s'applique tout de
     * suite, et l'entrée reste à rejouer après une mise à jour, pour retrouver le reste. La rejouer ne change rien à ce
     * qui est déjà appliqué.
     */
    private suspend fun applyKnownFields(entry: JournalEntry, type: EntityType, fromRemote: Boolean): ApplyOutcome {
        val known = JsonObject(entry.fields.filterKeys { knownField(type, it) })
        if (known.isNotEmpty() && !merge(entry.copy(fields = known), type)) return ApplyOutcome.REJECTED
        val kept = keepForLater(entry, fromRemote)
        if (known.isEmpty()) return if (kept) ApplyOutcome.DEFERRED else ApplyOutcome.REJECTED
        // Plus de place pour le reste : ce qui est connu reste appliqué.
        if (!kept) persistence.recordEntry(entry, pushed = fromRemote, applied = true)
        return ApplyOutcome.APPLIED
    }

    /**
     * Garde l'entrée jusqu'à une mise à jour, ou jusqu'au jour dont elle est datée. Rien ne dit ce qu'elle contient : au-delà
     * d'un plafond par auteur, on refuse, pour qu'un membre ou le dossier ne remplisse pas le téléphone (AJI-115).
     */
    private suspend fun keepForLater(entry: JournalEntry, fromRemote: Boolean): Boolean {
        val size = deferred[entry.authorId] ?: persistence.deferredBy(entry.authorId)
        val after = DeferredSize(size.count + 1, size.chars + entry.fields.toString().length)
        if (after.count > MAX_DEFERRED || after.chars > MAX_DEFERRED_CHARS) return false.also { deferred[entry.authorId] = size }
        persistence.recordEntry(entry, pushed = fromRemote, applied = false)
        deferred[entry.authorId] = after
        return true
    }

    /** Après une transaction défaite : ce qu'elle avait compté n'est pas gardé. */
    internal fun forgetSizes() = deferred.clear()

    private suspend fun settle(entry: JournalEntry) {
        persistence.markApplied(entry.id)
        deferred.remove(entry.authorId)
    }

    /**
     * Rattrape un champ perdu par une version d'avant AJI-112 : elle notait l'entrée appliquée et l'heure du champ, sans
     * savoir garder sa valeur. Celle-ci est remise si [entry] est toujours le dernier changement de ce champ.
     */
    suspend fun repair(entry: JournalEntry) = persistence.transaction {
        val type = knownType(entry.entityType) ?: return@transaction
        val state = persistence.loadState(type, entry.entityId) ?: return@transaction
        val clocks = persistence.loadClocks(type, entry.entityId)
        val lost = entry.fields.filter { (field, value) ->
            field != JournalEntry.FIELD_ID && knownField(type, field) && clocks[field] == entry.hlc && state[field] != value
        }
        if (lost.isEmpty() || !isWellFormed(entry)) return@transaction
        val winners = lost.filterKeys(tieBreak(entry, type, orAlone = true))
        if (winners.isNotEmpty()) persistence.saveState(type, entry.entityId, JsonObject(state + winners))
    }

    /**
     * Deux téléphones du même membre peuvent donner la même horloge à deux changements : le nœud est le membre (AJI-121).
     * Le plus grand id d'entrée l'emporte alors, partout, quel que soit l'ordre d'arrivée.
     * @param orAlone la réponse quand aucune autre entrée du journal ne dispute le champ.
     */
    private suspend fun tieBreak(entry: JournalEntry, type: EntityType, orAlone: Boolean): (String) -> Boolean {
        val rivals = persistence.entriesAt(type, entry.entityId, entry.hlc).filter { it.id != entry.id }
        return { field -> rivals.filter { field in it.fields }.let { if (it.isEmpty()) orAlone else it.all { r -> r.id < entry.id } } }
    }

    /** Vrai si l'horloge de l'entrée dépasse l'heure de ce téléphone de plus de [MAX_AHEAD_MILLIS]. */
    private fun isAhead(entry: JournalEntry): Boolean = isAhead(entry.hlc)

    private fun isAhead(hlc: String): Boolean {
        val wall = Hlc.parse(hlc)?.wallMillis ?: return false
        return wall - now() > MAX_AHEAD_MILLIS
    }

    /** Fusionne l'entrée dans l'état de l'entité ; faux si le résultat ne correspond pas au modèle. */
    private suspend fun merge(entry: JournalEntry, type: EntityType): Boolean {
        // Un champ écrit par ce téléphone quand sa date était fausse, loin dans le futur, ne doit pas rester gelé une fois
        // la date corrigée (AJI-111). Les autres téléphones, eux, ont mis cette entrée de côté.
        val clocks = persistence.loadClocks(type, entry.entityId).filterValues { !isAhead(it) }
        // Le journal n'est relu que s'il y a une égalité : c'est très rare.
        val winsTie = if (entry.fields.keys.any { clocks[it] == entry.hlc }) tieBreak(entry, type, orAlone = false) else { _ -> false }
        val result = JournalMerge.merge(persistence.loadState(type, entry.entityId), clocks, entry, winsTie)
        if (result.changed) {
            if (!persistence.saveState(type, entry.entityId, result.state)) return false
            persistence.saveClocks(type, entry.entityId, result.clocks)
        }
        return true
    }

    private fun isWellFormed(entry: JournalEntry): Boolean = entry.notebookId == notebookId &&
        UuidV7.isValid(entry.id) &&
        entry.entityId.isNotBlank() && entry.entityId.length <= MAX_ID_LENGTH &&
        entry.schemaVersion >= 1 &&
        Hlc.parse(entry.hlc)?.node == entry.authorId &&
        entry.fields.isNotEmpty() &&
        hasSaneFields(entry.fields) &&
        knownType(entry.entityType).let { it == null || FieldBounds.accepts(it, entry.fields) } &&
        respectsOwnership(entry)

    /**
     * Le dossier de synchro peut être modifié de l'extérieur : on ne garde que des champs de la forme
     * attendue (valeurs simples ou listes de valeurs simples), bornés en nombre et en taille.
     */
    private fun hasSaneFields(fields: JsonObject): Boolean = fields.size <= MAX_FIELDS && fields.all { (name, value) ->
        name.length <= MAX_FIELD_NAME && fieldName.matches(name) && when (value) {
            is JsonPrimitive -> isSane(value)
            is JsonArray -> value.size <= MAX_LIST_SIZE && value.all { it is JsonPrimitive && isSane(it) }
            else -> false
        }
    }

    private fun isSane(value: JsonPrimitive) = value.content.length <= MAX_TEXT_LENGTH

    /**
     * Chacun ne modifie que ce qui est à lui : son nom de membre, ses notes, ses avis et ses votes pour ce soir.
     * Leur id se termine par l'id de leur membre (voir RatingEntity.idFor, VisitOpinionEntity.idFor, TonightVotes.idFor).
     */
    private fun respectsOwnership(entry: JournalEntry): Boolean = when (knownType(entry.entityType)) {
        EntityType.MEMBER -> entry.entityId == entry.authorId
        EntityType.RATING, EntityType.VISIT_OPINION, EntityType.TONIGHT_VOTE -> entry.entityId.endsWith(":" + entry.authorId) &&
            (entry.fields[FIELD_MEMBER_ID] as? JsonPrimitive)?.content.let { it == null || it == entry.authorId }
        else -> true
    }

    companion object {
        /** Comme Firebase et l'horloge : un jour d'avance, pas plus. */
        const val MAX_AHEAD_MILLIS = 24 * 60 * 60 * 1000L
        const val MAX_ID_LENGTH = 200

        /** Par auteur. Largement de quoi attendre une mise à jour : un nouveau type d'entité sur 2 000 restos y tient. */
        const val MAX_DEFERRED = 5_000
        const val MAX_DEFERRED_CHARS = 5_000_000L
        const val MAX_FIELDS = 50
        const val MAX_FIELD_NAME = 64
        const val MAX_TEXT_LENGTH = 10_000
        const val MAX_LIST_SIZE = 100
        private const val FIELD_MEMBER_ID = "memberId"
        private val fieldName = Regex("^[A-Za-z][A-Za-z0-9_]*$")
    }
}

/**
 * Applique une entrée venue d'ailleurs (synchro, sauvegarde) : une valeur imprévue qui fait lever le code
 * la fait refuser, au lieu d'arrêter la synchro ou la restauration à chaque essai (AJI-40).
 * Les erreurs de la base (disque plein…) ne sont pas attrapées : l'entrée serait perdue.
 */
suspend fun JournalApplier.applyReceived(entry: JournalEntry, fromRemote: Boolean): ApplyOutcome = guarded { apply(entry, fromRemote) }

private suspend fun guarded(one: suspend () -> ApplyOutcome): ApplyOutcome = try {
    one()
} catch (e: RuntimeException) {
    if (isEntryFault(e)) ApplyOutcome.REJECTED else throw e
}

/** Ce qu'une valeur imprévue dans une entrée peut faire lever ; le reste (la base) n'est pas attrapé. */
private fun isEntryFault(e: RuntimeException) =
    e is IllegalArgumentException || e is IllegalStateException || e is ArithmeticException || e is DateTimeException

private class BatchAborted : RuntimeException()

/**
 * Applique [entries] dans une seule transaction (AJI-48) : une restauration ou une première synchro de dizaines de
 * milliers d'entrées n'en ouvre plus une par entrée. Si une entrée fait lever le code, le lot est annulé puis rejoué
 * entrée par entrée, pour ne refuser qu'elle sans rien garder à moitié écrit.
 * @return le résultat de chaque entrée, dans l'ordre.
 */
suspend fun JournalApplier.applyAll(entries: List<JournalEntry>, fromRemote: Boolean): List<ApplyOutcome> =
    inBatch(entries) { apply(it, fromRemote) }

/** Rejoue des entrées gardées pour plus tard, avec les mêmes garde-fous que leur réception (AJI-115). */
suspend fun JournalApplier.replayAll(entries: List<JournalEntry>): List<ApplyOutcome> = inBatch(entries, ::replay)

private suspend fun JournalApplier.inBatch(entries: List<JournalEntry>, one: suspend (JournalEntry) -> ApplyOutcome): List<ApplyOutcome> =
    try {
        inTransaction {
            entries.map { entry ->
                try {
                    one(entry)
                } catch (e: RuntimeException) {
                    if (isEntryFault(e)) throw BatchAborted() else throw e
                }
            }
        }
    } catch (_: BatchAborted) {
        forgetSizes()
        entries.map { guarded { one(it) } }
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
