package app.ajimi.data.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.room.withTransaction
import app.ajimi.data.CuisineRepository
import app.ajimi.data.DuplicateRepository
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.journal.RoomJournalPersistence.Companion.toEntry
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.PhotoWaitingEntity
import app.ajimi.data.notify.ChangeNotifier
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.photo.PhotoCleanup
import app.ajimi.data.photo.PhotoIndex
import app.ajimi.data.photo.PhotoSync
import app.ajimi.domain.journal.HlcClock
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.replayAll
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.Invitation
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.crypto.NewerCipherFormatException
import app.ajimi.sync.firebase.AccessRefusedException
import app.ajimi.sync.firebase.AccountLostException
import app.ajimi.sync.firebase.QuotaReachedException
import app.ajimi.sync.firebase.SetupRefusedException
import app.ajimi.sync.firebase.SnapshotTooLargeException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Running : SyncStatus

    /**
     * [absent] : les noms des membres pas encore reliés à ce transport ; [newer] : entrées et photos d'une version
     * plus récente d'Ajimi, mises de côté jusqu'à une mise à jour.
     */
    data class Done(val report: SyncReport, val absent: List<String> = emptyList(), val photosRefused: Int = 0, val newer: Int = 0) :
        SyncStatus
    data object NoTransport : SyncStatus
    data class Failed(val reason: SyncFailure) : SyncStatus
}

enum class SyncFailure {
    /** Dossier supprimé, ou accès retiré. */
    FOLDER,
    NETWORK,
    QUOTA,

    /** Ce téléphone a été retiré du carnet. */
    REMOVED,
    ACCOUNT_LOST,
    SETUP,

    /** Une entrée vient d'une version plus récente de l'app. */
    UPDATE_NEEDED,

    /** Firebase n'attend pas ce carnet, ou un autre téléphone l'a déjà créé. */
    NOT_ALLOWED,
    INVALID_CONFIG,

    /** Invitation périmée, déjà utilisée, ou annulée. */
    INVITATION,

    /** La clé reçue n'ouvre pas le carnet. */
    WRONG_KEY,

    /** L'invitation est pour un autre carnet, ou pour un autre membre que celui de ce téléphone. */
    OTHER_MEMBER,

    /** Ce téléphone est relié à un autre projet Firebase que celui de l'invitation. */
    OTHER_PROJECT,

    /** Le carnet en ligne n'a aucune des entrées de ce téléphone : peut-être un piège. */
    UNPROVEN,

    /** Ce téléphone a commencé à effacer le carnet en ligne, sans finir. */
    CLOSING,

    /** L'instantané en ligne dépasse ce que l'app accepte de lire (AJI-119). */
    TOO_LARGE,
}

/** Ce qu'une sauvegarde a fait de l'accès au carnet en ligne. */
sealed interface OnlineRestore {
    data object Back : OnlineRestore
    data class Failed(val reason: SyncFailure) : OnlineRestore
}

/** @param other pour une panne sans cause connue. */
internal fun IOException.toSyncFailure(other: SyncFailure): SyncFailure = when (this) {
    is QuotaReachedException -> SyncFailure.QUOTA
    is AccessRefusedException -> SyncFailure.REMOVED
    is AccountLostException -> SyncFailure.ACCOUNT_LOST
    is SetupRefusedException -> SyncFailure.SETUP
    is NewerCipherFormatException -> SyncFailure.UPDATE_NEEDED
    is NotebookNotAllowedException -> SyncFailure.NOT_ALLOWED
    is InvitationRefusedException -> SyncFailure.INVITATION
    is WrongKeyException -> SyncFailure.WRONG_KEY
    is OtherProjectException -> SyncFailure.OTHER_PROJECT
    is UnprovenNotebookException -> SyncFailure.UNPROVEN
    is NotebookClosingException -> SyncFailure.CLOSING
    is SnapshotTooLargeException -> SyncFailure.TOO_LARGE
    else -> other
}

/** Lance une passe de synchro avec le transport configuré, et passe de l'un à l'autre. */
@Singleton
class SyncRunner @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AjimiDatabase,
    private val meta: AppMetaRepository,
    private val session: NotebookSession,
    private val observeStatus: ObserveNotebookStatus,
    private val photoFiles: LocalPhotoFiles,
    private val changeNotifier: ChangeNotifier,
    private val cuisines: CuisineRepository,
    private val duplicates: DuplicateRepository,
    private val transports: SyncTransports,
) {
    private val mutex = Mutex()

    /**
     * Le JSON, le chiffrement, les empreintes et les photos d'une synchro : jamais sur le fil de l'écran, même lancée
     * depuis les Réglages (AJI-89). `internal` pour que les tests le vérifient.
     */
    internal var work: CoroutineDispatcher = Dispatchers.Default

    /** Change à chaque installation d'une nouvelle version. `internal` pour que les tests simulent une mise à jour. */
    internal var appBuild: String = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
    private val mutableStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = mutableStatus.asStateFlow()

    fun folder(): Flow<String?> = meta.observe(MetaKey.SYNC_FOLDER)
    fun onFirebase(): Flow<Boolean> = meta.observe(MetaKey.SYNC_TRANSPORT).map { it == ConfiguredSyncTransports.FIREBASE }
    fun lastSuccess(): Flow<String?> = meta.observe(MetaKey.SYNC_LAST_SUCCESS)
    fun onlineBytes(): Flow<Long?> = meta.observe(MetaKey.SYNC_ONLINE_BYTES).map { it?.toLongOrNull() }

    /** Garde l'accès au dossier choisi après redémarrage. Un dossier déjà utilisé reprend où on l'avait laissé (AJI-93). */
    suspend fun setFolder(uri: Uri): Unit = withContext(work) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val previous = meta.observe(MetaKey.SYNC_FOLDER).first()?.toUri()
        if (previous != null) runCatching { context.contentResolver.releasePersistableUriPermission(previous, flags) }
        context.contentResolver.takePersistableUriPermission(uri, flags)
        if (previous == uri) return@withContext
        db.withTransaction {
            if (onFirebase().first()) {
                // Le dossier attend : Firebase garde son curseur, le dossier sera repris par useFolder.
                meta.set(MetaKey.SYNC_FOLDER, uri.toString())
            } else {
                val points = leave()
                meta.set(MetaKey.SYNC_FOLDER, uri.toString())
                // Un autre dossier n'a pas ce que l'ancien avait déjà reçu, sauf si on y revient (AJI-93).
                arrive(ResumePoints.folder(uri.toString()), points, resume = true)
            }
        }
    }

    /**
     * Crée le carnet sur Firebase et s'en sert désormais à la place du dossier. Rien ne change si cela échoue.
     * @return ce qui a empêché, ou `null`.
     */
    suspend fun useFirebase(projectId: String, apiKey: String): SyncFailure? = withContext(work) { useFirebaseLocked(projectId, apiKey) }

    private suspend fun useFirebaseLocked(projectId: String, apiKey: String): SyncFailure? = mutex.withLock {
        val notebook = observeStatus().first() as? NotebookStatus.Configured ?: error("Carnet pas encore configuré")
        try {
            transports.foundFirebase(projectId, apiKey, notebook)
        } catch (_: IllegalArgumentException) {
            return SyncFailure.INVALID_CONFIG
        } catch (e: IOException) {
            return e.toSyncFailure(SyncFailure.NETWORK)
        }
        switchTo(ConfiguredSyncTransports.FIREBASE)
        null
    }

    /** Reprend Firebase après un retour au dossier. @return faux si ce téléphone n'est pas encore entré dans le carnet en ligne. */
    suspend fun backToFirebase(): Boolean = withContext(work) { backToFirebaseLocked() }

    private suspend fun backToFirebaseLocked(): Boolean = mutex.withLock {
        val notebook = observeStatus().first() as? NotebookStatus.Configured ?: return false
        if (!transports.isLinkedToFirebase(notebook.notebookId)) return false
        switchTo(ConfiguredSyncTransports.FIREBASE, resume = true)
        true
    }

    /**
     * Entre dans le carnet en ligne avec une [invitation], et s'en sert désormais. Sur un téléphone neuf, il devient le
     * carnet du téléphone. Sinon, l'invitation doit être pour ce carnet et ce membre. Rien ne change si cela échoue.
     * @return ce qui a empêché, ou `null`.
     */
    suspend fun join(invitation: Invitation): SyncFailure? = withContext(work) { joinLocked(invitation) }

    private suspend fun joinLocked(invitation: Invitation): SyncFailure? = mutex.withLock {
        val firebase = requireNotNull(invitation.firebase) { "Invitation par dossier" }
        val notebook = observeStatus().first() as? NotebookStatus.Configured
        if (notebook != null && notebook != NotebookStatus.Configured(invitation.notebookId, firebase.memberId)) {
            return SyncFailure.OTHER_MEMBER
        }
        try {
            transports.joinFirebase(invitation.notebookId, firebase, known())
        } catch (_: IllegalArgumentException) {
            return SyncFailure.INVALID_CONFIG
        } catch (e: IOException) {
            return e.toSyncFailure(SyncFailure.NETWORK)
        }
        db.withTransaction {
            switchTo(ConfiguredSyncTransports.FIREBASE)
            meta.set(MetaKey.NOTEBOOK_ID, invitation.notebookId)
            meta.set(MetaKey.MEMBER_ID, firebase.memberId)
        }
        null
    }

    /** Les entrées de ce téléphone, pour reconnaître son carnet en ligne ; `null` s'il n'en a aucune. */
    private suspend fun known(): KnownEntries? {
        if (!db.journalDao().any()) return null
        return KnownEntries { envelope ->
            val local = db.journalDao().entry(envelope.id)?.toEntry()
            local != null && EnvelopeCodec.decode(envelope) == local
        }
    }

    /** De quoi revenir au carnet en ligne, pour une sauvegarde **chiffrée** ; `null` si ce téléphone n'y est pas relié. */
    suspend fun firebaseAccess(): String? =
        (observeStatus().first() as? NotebookStatus.Configured)?.let { transports.firebaseAccess(it.notebookId) }

    /**
     * Revient au carnet en ligne avec l'[access] trouvé dans la sauvegarde de [memberId]. Seulement si ce téléphone est
     * à ce membre et n'a encore aucune synchro : une sauvegarde ne change jamais celle qui marche.
     */
    suspend fun recover(memberId: String?, access: String): OnlineRestore? = withContext(work) { recoverLocked(memberId, access) }

    private suspend fun recoverLocked(memberId: String?, access: String): OnlineRestore? = mutex.withLock {
        val notebook = observeStatus().first() as? NotebookStatus.Configured ?: return null
        if (notebook.memberId != memberId || onFirebase().first() || folder().first() != null) return null
        if (transports.isLinkedToFirebase(notebook.notebookId)) return null
        try {
            transports.recoverFirebase(notebook, access, known())
        } catch (_: IllegalArgumentException) {
            return OnlineRestore.Failed(SyncFailure.INVALID_CONFIG)
        } catch (e: IOException) {
            return OnlineRestore.Failed(e.toSyncFailure(SyncFailure.NETWORK))
        }
        switchTo(ConfiguredSyncTransports.FIREBASE)
        OnlineRestore.Back
    }

    /**
     * Efface le carnet de Firebase, pour tout le monde, après avoir reçu ce qui y était encore. Le carnet reste sur les
     * téléphones. Interrompu, il suffit de recommencer.
     * @return ce qui a empêché, ou `null`.
     */
    suspend fun eraseOnline(): SyncFailure? = withContext(work) { eraseOnlineLocked() }

    private suspend fun eraseOnlineLocked(): SyncFailure? = mutex.withLock {
        val notebook = observeStatus().first() as? NotebookStatus.Configured ?: error("Carnet pas encore configuré")
        if (!runLocked()) {
            val reason = (mutableStatus.value as? SyncStatus.Failed)?.reason
            if (reason != SyncFailure.CLOSING) return reason ?: SyncFailure.NETWORK
        }
        try {
            transports.eraseFirebase(notebook.notebookId)
        } catch (e: IOException) {
            return e.toSyncFailure(SyncFailure.NETWORK)
        }
        switchTo(null, resume = true, forget = ResumePoints.FIREBASE)
        null
    }

    /** Revient au dossier partagé, qui reçoit alors tout ce qui a été fait entre-temps. Le carnet reste sur Firebase. */
    suspend fun useFolder() = withContext(work) { useFolderLocked() }

    private suspend fun useFolderLocked() = mutex.withLock { switchTo(null, resume = true) }

    /**
     * D'un bloc : sinon, une coupure laisserait le nouveau transport avec le curseur de l'ancien.
     * [resume] : on revient à un transport déjà utilisé, qui reprend là où on l'avait quitté (AJI-93). Sinon (carnet en
     * ligne créé, rejoint ou retrouvé), il part de zéro. [forget] : un transport qui n'existe plus (carnet effacé).
     */
    private suspend fun switchTo(transport: String?, resume: Boolean = false, forget: String? = null) {
        db.withTransaction {
            val points = leave() - setOfNotNull(forget)
            meta.set(MetaKey.SYNC_TRANSPORT, transport)
            meta.set(MetaKey.SYNC_LAST_SUCCESS, null)
            meta.set(MetaKey.SYNC_ONLINE_BYTES, null)
            arrive(keyOf(transport), points, resume)
        }
        mutableStatus.value = SyncStatus.Idle
    }

    /** Ce que le transport actuel accepte de ce téléphone, connu à la dernière synchro ; `null` avant. */
    @Volatile
    private var ownEntriesOnly: Boolean? = null

    private suspend fun keyOf(transport: String?): String? = when (transport) {
        ConfiguredSyncTransports.FIREBASE -> ResumePoints.FIREBASE
        else -> meta.observe(MetaKey.SYNC_FOLDER).first()?.let(ResumePoints::folder)
    }

    /** Note où reprendre le transport qu'on quitte. @return tous les points de reprise. */
    private suspend fun leave(): Map<String, ResumePoint> {
        val points = ResumePoints.decode(meta.observe(MetaKey.SYNC_RESUME).first())
        val key = keyOf(meta.observe(MetaKey.SYNC_TRANSPORT).first()) ?: return points
        // Un membre (pas le propriétaire) n'envoie à Firebase que ses propres entrées : celles des autres y restent « à
        // envoyer » et ne comptent pas. Sans synchro depuis le démarrage, on ne le sait pas : on compte tout, par prudence.
        val author = if (key == ResumePoints.FIREBASE && ownEntriesOnly == true) {
            (observeStatus().first() as? NotebookStatus.Configured)?.memberId
        } else {
            null
        }
        return points + (key to ResumePoint(meta.observe(MetaKey.SYNC_CURSOR).first(), db.journalDao().pushedMark(author)))
    }

    /** Reprend [key] à son point noté si [resume], sinon de zéro : il n'a rien reçu, tout lui est renvoyé. */
    private suspend fun arrive(key: String?, points: Map<String, ResumePoint>, resume: Boolean) {
        val point = key?.takeIf { resume }?.let(points::get)
        meta.set(MetaKey.SYNC_CURSOR, point?.cursor)
        // Renvoyer une entrée qu'il aurait déjà est sans effet, juste du travail en plus.
        if (point == null) db.journalDao().markAllPending() else db.journalDao().markPendingAfter(point.mark)
        meta.set(MetaKey.SYNC_RESUME, ResumePoints.encode(points - setOfNotNull(key)))
    }

    /** @return faux si la synchro n'a pas pu se faire (pas de carnet, pas de transport, transport inaccessible). */
    suspend fun run(): Boolean = withContext(work) { mutex.withLock { runLocked() } }

    private suspend fun runLocked(): Boolean {
        val notebook = observeStatus().first() as? NotebookStatus.Configured ?: return false
        repairOnce()
        replayDeferred()
        // Sans attendre le dossier : une photo supprimée quitte ce téléphone même s'il n'y a pas de synchro.
        val photoIndex = RoomPhotoIndex()
        val cleanup = PhotoCleanup(photoFiles, photoIndex)
        cleanup.cleanPhone(System.currentTimeMillis())
        val onFirebase = onFirebase().first()
        return try {
            val transport = transports.current(notebook)
            if (transport == null) {
                cuisines.tidy()
                duplicates.follow()
                mutableStatus.value = SyncStatus.NoTransport
                return false
            }
            mutableStatus.value = SyncStatus.Running
            ownEntriesOnly = transport.ownEntriesOnly
            val backend = transport.backend
            val parts = session.parts()
            val outbox = RoomOutbox(author = notebook.memberId.takeIf { transport.ownEntriesOnly })
            val report = SyncEngine(
                backend,
                parts.applier,
                parts.clock,
                outbox,
                MetaCursors(keepRefused = transport.compaction != null),
            ).run()
            // Après avoir reçu les changements des autres, pour ne pas réécrire un type qu'ils viennent de changer,
            // et pour que leurs visites suivent une fiche fusionnée ici (AJI-57).
            cuisines.tidy()
            duplicates.follow()
            // Les photos après le journal : on sait alors lesquelles les autres membres ont ajoutées.
            val photos = PhotoSync(backend, photoFiles, photoIndex, cleanup).run(System.currentTimeMillis())
            meta.set(MetaKey.SYNC_LAST_SUCCESS, System.currentTimeMillis().toString())
            meta.set(MetaKey.SYNC_ONLINE_BYTES, transport.onlineBytes?.invoke()?.toString())
            mutableStatus.value = SyncStatus.Done(report, absent(transport), photos.refused, report.newer + photos.newer)
            // Après le journal et les photos : la notification ne doit pas faire échouer la synchro.
            runCatching { changeNotifier.notify(report, notebook.memberId) }
            tidy(transport, System.currentTimeMillis())
            true
        } catch (e: IOException) {
            mutableStatus.value = SyncStatus.Failed(e.toSyncFailure(if (onFirebase) SyncFailure.NETWORK else SyncFailure.FOLDER))
            false
        } catch (_: SecurityException) {
            // L'accès au dossier a été retiré (dossier supprimé, permission révoquée).
            mutableStatus.value = SyncStatus.Failed(SyncFailure.FOLDER)
            false
        }
    }

    /**
     * Le ménage du journal (AJI-110), après une synchro réussie, sans jamais la faire échouer : les entrées remplacées
     * sont oubliées ici une fois par semaine ; le propriétaire compacte le journal en ligne une fois par jour.
     */
    private suspend fun tidy(transport: SyncTransport, now: Long) {
        if (isDue(MetaKey.JOURNAL_TIDIED, TIDY_EVERY_MILLIS, now)) {
            db.journalDao().forgetReplaced()
            meta.set(MetaKey.JOURNAL_TIDIED, now.toString())
        }
        val compaction = transport.compaction ?: return
        if (!isDue(MetaKey.SYNC_COMPACTION_CHECK, COMPACT_EVERY_MILLIS, now)) return
        try {
            val refused = refused()
            // Trop pour être triées : on ne compacte plus, plutôt que d'en perdre.
            if (refused.size <
                MAX_REFUSED
            ) {
                compaction.run(refused) { db.journalDao().stillCounting().map { EnvelopeCodec.encode(it.toEntry()) } }
            }
            meta.set(MetaKey.SYNC_COMPACTION_CHECK, now.toString())
        } catch (_: IOException) {
            // On réessaiera à la prochaine synchro.
        }
    }

    private suspend fun isDue(key: MetaKey, every: Long, now: Long): Boolean {
        val last = meta.observe(key).first()?.toLongOrNull() ?: return true
        return now - last !in 0 until every
    }

    /** Les membres du carnet que ce transport ne connaît pas : leurs changements n'arrivent pas, ni les nôtres chez eux. */
    private suspend fun absent(transport: SyncTransport): List<String> {
        val present = transport.members?.invoke() ?: return emptyList()
        return db.memberDao().observeActive().first().filter { it.id !in present }.map { it.name }
    }

    /** Les champs reçus par une version qui ne les connaissait pas encore, et les a perdus (AJI-112). */
    private suspend fun repairOnce() {
        if (meta.observe(MetaKey.JOURNAL_REPAIRED).first() != null) return
        val applier = session.parts().applier
        db.journalDao().stillCounting().chunked(SyncEngine.BATCH_SIZE).forEach { batch ->
            applier.inTransaction { batch.forEach { applier.repair(it.toEntry()) } }
        }
        meta.set(MetaKey.JOURNAL_REPAIRED, "1")
    }

    /**
     * Les entrées gardées pour plus tard : toutes après une mise à jour de l'app, qui sait peut-être les lire (nouveau type
     * d'entité, nouveau champ…). Sinon, seulement celles datées dans le futur dont le jour vient d'arriver (AJI-115).
     */
    private suspend fun replayDeferred() {
        val until = HlcClock.ceiling(System.currentTimeMillis())
        val updated = meta.observe(MetaKey.DEFERRED_REPLAYED_BY).first() != appBuild
        val after = if (updated) "" else meta.observe(MetaKey.DEFERRED_REPLAYED_UNTIL).first().orEmpty()
        val ids = db.journalDao().deferred(after, until)
        if (ids.isNotEmpty()) {
            val applier = session.parts().applier
            ids.chunked(SyncEngine.BATCH_SIZE).forEach { batch -> applier.replayAll(db.journalDao().entries(batch).map { it.toEntry() }) }
        }
        meta.set(MetaKey.DEFERRED_REPLAYED_UNTIL, until)
        if (updated) meta.set(MetaKey.DEFERRED_REPLAYED_BY, appBuild)
    }

    /** @param author pour n'envoyer que ses entrées : celles des autres, remises par une restauration, attendent (AJI-42). */
    private inner class RoomOutbox(private val author: String?) : SyncOutbox {
        override suspend fun pending(limit: Int): List<JournalEntry> = with(db.journalDao()) {
            if (author == null) pending(limit) else pendingOf(author, limit)
        }.map { it.toEntry() }

        override suspend fun markPushed(ids: List<String>) = db.journalDao().markPushed(ids)
    }

    private inner class RoomPhotoIndex : PhotoIndex {
        override suspend fun referenced() = db.photoDao().referencedHashes()
        override suspend fun removed() = db.photoDao().removedHashes()
        override suspend fun waiting() = db.photoDao().waiting().associate { it.sha256 to it.since }
        override suspend fun saveWaiting(waiting: Map<String, Long>) =
            db.photoDao().replaceWaiting(waiting.map { PhotoWaitingEntity(it.key, it.value) })
    }

    private suspend fun refused(): Set<String> =
        meta.observe(MetaKey.SYNC_REFUSED).first()?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    private inner class MetaCursors(private val keepRefused: Boolean) : SyncCursorStore {
        override suspend fun refused(ids: List<String>) {
            if (keepRefused) meta.set(MetaKey.SYNC_REFUSED, (refused() + ids).take(MAX_REFUSED).joinToString("\n"))
        }

        override suspend fun load(): SyncCursor? = meta.observe(MetaKey.SYNC_CURSOR).first()?.let(::SyncCursor)
        override suspend fun save(cursor: SyncCursor) = meta.set(MetaKey.SYNC_CURSOR, cursor.value)
    }
}

private const val TIDY_EVERY_MILLIS = 7L * 24 * 60 * 60 * 1000

/** Entrées refusées que le propriétaire retient pour ses instantanés. */
internal const val MAX_REFUSED = 2_000

private const val COMPACT_EVERY_MILLIS = 24L * 60 * 60 * 1000
