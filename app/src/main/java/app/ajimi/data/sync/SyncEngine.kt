package app.ajimi.data.sync

import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.applyReceived
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Les entrées locales à envoyer, côté Room ou en mémoire. */
interface SyncOutbox {
    suspend fun pending(limit: Int): List<JournalEntry>
    suspend fun markPushed(ids: List<String>)
}

interface SyncCursorStore {
    suspend fun load(): SyncCursor?
    suspend fun save(cursor: SyncCursor)
}

/**
 * [changes] : les entrées reçues et appliquées à cette passe ; [firstPull] : première lecture du dossier
 * (arrivée dans un carnet, nouveau dossier), où tout le carnet arrive d'un coup ;
 * [held] : les entrées d'ici que le transport refuse pour l'instant, gardées pour la prochaine fois ;
 * [newer] : les entrées d'une version plus récente d'Ajimi, mises de côté jusqu'à une mise à jour (AJI-84).
 */
data class SyncReport(
    val pushed: Int,
    val received: Int,
    val applied: Int,
    val rejected: Int,
    val changes: List<JournalEntry> = emptyList(),
    val firstPull: Boolean = false,
    val held: Int = 0,
    val newer: Int = 0,
)

/**
 * Une passe de synchro : envoie le journal local, puis applique ce que les autres membres ont envoyé.
 * Le transport ([SyncBackend]) peut être le dossier partagé ou, plus tard, le serveur : rien ici n'en dépend.
 */
class SyncEngine(
    private val backend: SyncBackend,
    private val applier: JournalApplier,
    private val clock: HlcClock,
    private val outbox: SyncOutbox,
    private val cursors: SyncCursorStore,
) {
    suspend fun run(): SyncReport {
        var pushed = 0
        // Refusées par le transport : elles restent à envoyer, sans retenir les suivantes.
        val held = mutableSetOf<String>()
        while (true) {
            val batch = outbox.pending(BATCH_SIZE + held.size).filter { it.id !in held }
            if (batch.isEmpty()) break
            val refused = backend.push(batch.map(EnvelopeCodec::encode))
            val sent = batch.map { it.id }.filter { it !in refused }
            outbox.markPushed(sent)
            held += refused
            pushed += sent.size
            if (batch.size < BATCH_SIZE) break
        }

        val cursor = cursors.load()
        val result = backend.pull(cursor)
        val changes = mutableListOf<JournalEntry>()
        var applied = 0
        var rejected = result.rejected
        for (envelope in result.envelopes) {
            val entry = EnvelopeCodec.decode(envelope)
            val hlc = entry?.let { Hlc.parse(it.hlc) }
            if (entry == null || hlc == null) {
                rejected++
                continue
            }
            val outcome = applier.applyReceived(entry, fromRemote = true)
            // Seulement une fois l'entrée acceptée : une entrée refusée ne touche pas notre horloge (AJI-40).
            // Un téléphone très en avance ne la fait pas avancer non plus, mais son changement est gardé.
            if (outcome != ApplyOutcome.REJECTED) clock.receive(hlc)
            when (outcome) {
                ApplyOutcome.APPLIED -> {
                    applied++
                    changes += entry
                }
                ApplyOutcome.DEFERRED -> applied++
                ApplyOutcome.REJECTED -> rejected++
                ApplyOutcome.DUPLICATE -> Unit
            }
        }
        cursors.save(result.cursor)
        return SyncReport(
            pushed = pushed,
            received = result.envelopes.size + result.rejected,
            applied = applied,
            rejected = rejected,
            changes = changes,
            firstPull = cursor == null,
            held = held.size,
            newer = result.newer,
        )
    }

    companion object {
        const val BATCH_SIZE = 500
    }
}

/** Passage d'une entrée du journal à l'enveloppe opaque transportée par la synchro, et retour. */
object EnvelopeCodec {
    @Serializable
    private data class Body(val entityType: String, val entityId: String, val fields: JsonObject)

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(entry: JournalEntry) = SyncEnvelope(
        id = entry.id,
        notebookId = entry.notebookId,
        authorId = entry.authorId,
        hlc = entry.hlc,
        schemaVersion = entry.schemaVersion,
        body = json.encodeToString(Body.serializer(), Body(entry.entityType, entry.entityId, entry.fields)),
    )

    /** `null` si le contenu est illisible. */
    fun decode(envelope: SyncEnvelope): JournalEntry? {
        if (envelope.body.length > MAX_BODY_CHARS) return null
        val body = runCatching { json.decodeFromString(Body.serializer(), envelope.body) }.getOrNull() ?: return null
        return JournalEntry(
            id = envelope.id,
            notebookId = envelope.notebookId,
            authorId = envelope.authorId,
            hlc = envelope.hlc,
            schemaVersion = envelope.schemaVersion,
            entityType = body.entityType,
            entityId = body.entityId,
            fields = body.fields,
        )
    }

    private const val MAX_BODY_CHARS = 64 * 1024
}
