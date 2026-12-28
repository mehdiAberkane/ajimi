package app.ajimi.data.sync

import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.applyAll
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

    /** Les entrées reçues que ce téléphone a refusées : la compaction ne doit pas les perdre pour les autres (AJI-113). */
    suspend fun refused(ids: List<String>) = Unit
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
    private val pageSize: Int = PAGE_SIZE,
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

        // Page par page, la position sauvée après chacune : une synchro coupée reprend où elle en était (AJI-48).
        val first = cursors.load()
        var cursor = first
        val changes = mutableListOf<JournalEntry>()
        var received = 0
        var applied = 0
        var rejected = 0
        var newer = 0
        var more: Boolean
        do {
            val page = backend.pull(cursor, pageSize)
            received += page.envelopes.size + page.rejected
            rejected += page.rejected
            newer = page.newer
            val refused = mutableListOf<String>()
            val entries = page.envelopes.mapNotNull { envelope ->
                EnvelopeCodec.decode(envelope)?.takeIf { Hlc.parse(it.hlc) != null }.also { if (it == null) refused += envelope.id }
            }
            for (batch in entries.chunked(BATCH_SIZE)) {
                applier.applyAll(batch, fromRemote = true).forEachIndexed { i, outcome ->
                    val entry = batch[i]
                    // Seulement une fois l'entrée acceptée : une entrée refusée ne touche pas notre horloge (AJI-40).
                    // Un téléphone très en avance ne la fait pas avancer non plus, mais son changement est gardé.
                    if (outcome != ApplyOutcome.REJECTED) Hlc.parse(entry.hlc)?.let(clock::receive)
                    when (outcome) {
                        ApplyOutcome.APPLIED -> {
                            applied++
                            changes += entry
                        }
                        ApplyOutcome.DEFERRED -> applied++
                        ApplyOutcome.REJECTED -> refused += entry.id
                        ApplyOutcome.DUPLICATE -> Unit
                    }
                }
            }
            // Une page vide qui en annonce d'autres sans avancer bouclerait : on s'arrête.
            val stuck = page.envelopes.isEmpty() && page.rejected == 0 && page.cursor == cursor
            rejected += refused.size
            // Avant la position : coupé entre les deux, on les relira.
            if (refused.isNotEmpty()) cursors.refused(refused)
            cursors.save(page.cursor)
            cursor = page.cursor
            more = page.more
        } while (more && !stuck)
        // Après l'enregistrement, jamais avant : les autres peuvent alors effacer ce que ce téléphone a lu (AJI-116).
        if (!more) backend.saved(cursor).let { if (it != cursor) cursors.save(it) }
        return SyncReport(
            pushed = pushed,
            received = received,
            applied = applied,
            rejected = rejected,
            changes = changes,
            firstPull = first == null,
            held = held.size,
            newer = newer,
        )
    }

    companion object {
        const val BATCH_SIZE = 500

        /** Entrées reçues gardées en mémoire à la fois, et appliquées avant de sauver la position. */
        const val PAGE_SIZE = 2_000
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
