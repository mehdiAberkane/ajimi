package app.ajimi.data.journal

import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.sync.SyncTrigger
import app.ajimi.domain.backup.RestorePreview
import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.JournalApplier
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.JournalWriter
import app.ajimi.domain.journal.applyReceived
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Point d'entrée unique pour modifier le carnet : chaque modification devient une entrée du journal.
 * Les dépôts de l'UI ne font jamais d'upsert direct dans les tables du carnet.
 */
@Singleton
class NotebookSession @Inject constructor(
    private val db: AjimiDatabase,
    private val persistence: RoomJournalPersistence,
    private val observeStatus: ObserveNotebookStatus,
    private val syncTrigger: SyncTrigger,
) {
    private val mutex = Mutex()
    private val quiet = AtomicInteger()
    private var cached: Pair<NotebookStatus.Configured, Parts>? = null

    /** L'heure du téléphone. `internal` pour que les tests la règlent mal. */
    internal var wallClock: () -> Long = System::currentTimeMillis

    class Parts(val clock: HlcClock, val applier: JournalApplier, val writer: JournalWriter)

    /**
     * @throws IllegalStateException si le carnet n'est pas encore créé ou rejoint sur ce téléphone.
     * Dans [together], l'état du carnet n'est lu qu'une fois pour tout le bloc (AJI-92).
     */
    suspend fun parts(): Parts = currentCoroutineContext()[Batch]?.parts ?: load()

    private suspend fun load(): Parts = mutex.withLock {
        val status = observeStatus().first() as? NotebookStatus.Configured
            ?: error("Carnet pas encore configuré")
        cached?.takeIf { it.first == status }?.let { return it.second }
        val last = db.journalDao().maxHlc(HlcClock.ceiling(wallClock()))?.let(Hlc::parse)
        val clock = HlcClock(status.memberId, { wallClock() }, initial = last?.let { Hlc(it.wallMillis, it.counter, status.memberId) })
        val applier = JournalApplier(persistence, status.notebookId, now = { wallClock() })
        Parts(clock, applier, JournalWriter(applier, clock, status.notebookId, status.memberId))
            .also { cached = status to it }
    }

    /**
     * La première entrée d'un carnet que ce téléphone n'a pas encore, et [adopt] qui en fait le sien : ensemble ou pas du tout.
     * @return faux si l'entrée est refusée : [adopt] n'a pas été appelé.
     */
    suspend fun begin(notebookId: String, entry: JournalEntry, adopt: suspend () -> Unit): Boolean = persistence.transaction {
        val outcome = JournalApplier(persistence, notebookId, now = { wallClock() }).applyReceived(entry, fromRemote = false)
        (outcome != ApplyOutcome.REJECTED).also { if (it) adopt() }
    }

    /** Les empreintes de toutes les photos dont parle le journal. */
    suspend fun knownPhotos(): List<String> = db.photoDao().knownHashes()

    /** Pour savoir ce qu'une sauvegarde changerait, sans rien écrire. */
    fun restorePreview(notebookId: String) = RestorePreview(persistence, notebookId) { wallClock() }

    suspend fun memberId(): String = (observeStatus().first() as? NotebookStatus.Configured)?.memberId
        ?: error("Carnet pas encore configuré")

    /** Crée ou remplace toute l'entité (tous ses champs). */
    suspend fun <T> put(type: EntityType, id: String, entity: T, serializer: KSerializer<T>): JournalEntry =
        write(type, id, changedFields(null, entity, serializer))

    /**
     * Écrit seulement les champs qui diffèrent de [before] : une modification faite en même temps
     * sur l'autre téléphone, sur un autre champ, n'est pas écrasée.
     * @return `null` si rien n'a changé.
     */
    suspend fun <T> save(type: EntityType, id: String, before: T?, after: T, serializer: KSerializer<T>): JournalEntry? {
        val fields = changedFields(before, after, serializer)
        return if (fields.isEmpty()) null else write(type, id, fields)
    }

    /** Change seulement les champs donnés. */
    suspend fun patch(type: EntityType, id: String, fields: Map<String, JsonElement>): JournalEntry = write(type, id, fields)

    private suspend fun write(type: EntityType, id: String, fields: Map<String, JsonElement>): JournalEntry =
        parts().writer.write(type, id, JsonObject(fields)).also { if (quiet.get() == 0) syncTrigger.requestSoon() }

    /** Beaucoup d'écritures qui vont ensemble : toutes ou aucune, en une transaction, et une seule demande de synchro. */
    suspend fun <R> together(block: suspend () -> R): R {
        if (currentCoroutineContext()[Batch] != null) return block()
        val parts = load()
        return quietly { persistence.transaction { withContext(Batch(parts)) { block() } } }
    }

    /** Les pièces du carnet, lues une fois pour un bloc [together]. */
    private class Batch(val parts: Parts) : AbstractCoroutineContextElement(Batch) {
        companion object Key : CoroutineContext.Key<Batch>
    }

    /** Beaucoup d'écritures d'affilée (un import) : une seule demande de synchro, à la fin. */
    suspend fun <R> quietly(block: suspend () -> R): R {
        quiet.incrementAndGet()
        try {
            return block()
        } finally {
            // Des groupes imbriqués (un import par paquets) : une seule demande, quand le dernier se termine.
            if (quiet.decrementAndGet() == 0) syncTrigger.requestSoon()
        }
    }

    companion object {
        /** Les champs de [after] (sans l'id) dont la valeur JSON diffère de celle de [before]. */
        fun <T> changedFields(before: T?, after: T, serializer: KSerializer<T>): Map<String, JsonElement> {
            fun encode(value: T) = RoomJournalPersistence.JSON.encodeToJsonElement(serializer, value).jsonObject
            val old = before?.let(::encode).orEmpty()
            return encode(after).filter { (key, value) -> key != JournalEntry.FIELD_ID && old[key] != value }
        }
    }
}
