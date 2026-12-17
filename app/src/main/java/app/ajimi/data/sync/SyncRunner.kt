package app.ajimi.data.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import app.ajimi.data.CuisineRepository
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.journal.RoomJournalPersistence.Companion.toEntry
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.PhotoWaitingEntity
import app.ajimi.data.notify.ChangeNotifier
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.photo.PhotoCleanup
import app.ajimi.data.photo.PhotoIndex
import app.ajimi.data.photo.PhotoSync
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.folder.FolderSyncBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data object Running : SyncStatus
    data class Done(val report: SyncReport) : SyncStatus
    data object NoFolder : SyncStatus
    data object FolderUnavailable : SyncStatus
}

/** Lance une passe de synchro avec le transport configuré (le dossier partagé en V1). */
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
) {
    private val mutex = Mutex()
    private val mutableStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = mutableStatus.asStateFlow()

    fun folder(): Flow<String?> = meta.observe(MetaKey.SYNC_FOLDER)
    fun lastSuccess(): Flow<String?> = meta.observe(MetaKey.SYNC_LAST_SUCCESS)

    /** Garde l'accès au dossier choisi après redémarrage, et repart de zéro pour le curseur. */
    suspend fun setFolder(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        meta.observe(MetaKey.SYNC_FOLDER).first()?.toUri()?.let { previous ->
            runCatching { context.contentResolver.releasePersistableUriPermission(previous, flags) }
        }
        context.contentResolver.takePersistableUriPermission(uri, flags)
        meta.set(MetaKey.SYNC_FOLDER, uri.toString())
        meta.set(MetaKey.SYNC_CURSOR, null)
    }

    /** @return faux si la synchro n'a pas pu se faire (pas de carnet, pas de dossier, dossier inaccessible). */
    suspend fun run(): Boolean = mutex.withLock {
        val notebook = observeStatus().first() as? NotebookStatus.Configured ?: return false
        replayDeferred()
        // Sans attendre le dossier : une photo supprimée quitte ce téléphone même s'il n'y a pas de synchro.
        val photoIndex = RoomPhotoIndex()
        val cleanup = PhotoCleanup(photoFiles, photoIndex)
        cleanup.cleanPhone(System.currentTimeMillis())
        val folder = meta.observe(MetaKey.SYNC_FOLDER).first()
        if (folder == null) {
            cuisines.tidy()
            mutableStatus.value = SyncStatus.NoFolder
            return false
        }
        mutableStatus.value = SyncStatus.Running
        try {
            val backend = FolderSyncBackend(SafFileStore(context, folder.toUri()), notebook.notebookId)
            val parts = session.parts()
            val report = SyncEngine(backend, parts.applier, parts.clock, RoomOutbox(), MetaCursors()).run()
            // Après avoir reçu les changements des autres, pour ne pas réécrire un type qu'ils viennent de changer.
            cuisines.tidy()
            // Les photos après le journal : on sait alors lesquelles les autres membres ont ajoutées.
            PhotoSync(backend, photoFiles, photoIndex, cleanup).run(System.currentTimeMillis())
            meta.set(MetaKey.SYNC_LAST_SUCCESS, System.currentTimeMillis().toString())
            mutableStatus.value = SyncStatus.Done(report)
            // Après le journal et les photos : la notification ne doit pas faire échouer la synchro.
            runCatching { changeNotifier.notify(report, notebook.memberId) }
            true
        } catch (_: IOException) {
            mutableStatus.value = SyncStatus.FolderUnavailable
            false
        } catch (_: SecurityException) {
            // L'accès au dossier a été retiré (dossier supprimé, permission révoquée).
            mutableStatus.value = SyncStatus.FolderUnavailable
            false
        }
    }

    /**
     * Les entrées reçues avant une mise à jour de l'app (nouveau type d'entité…) sont gardées sans être appliquées :
     * on les rejoue à chaque synchro, avant tout, pour qu'elles prennent effet dès que l'app sait les lire.
     */
    private suspend fun replayDeferred() {
        val deferred = db.journalDao().deferred()
        if (deferred.isEmpty()) return
        val applier = session.parts().applier
        deferred.forEach { applier.replay(it.toEntry()) }
    }

    private inner class RoomOutbox : SyncOutbox {
        override suspend fun pending(limit: Int): List<JournalEntry> = db.journalDao().pending(limit).map {
            it.toEntry()
        }

        override suspend fun markPushed(ids: List<String>) = db.journalDao().markPushed(ids)
    }

    private inner class RoomPhotoIndex : PhotoIndex {
        override suspend fun referenced() = db.photoDao().referencedHashes()
        override suspend fun removed() = db.photoDao().removedHashes()
        override suspend fun waiting() = db.photoDao().waiting().associate { it.sha256 to it.since }
        override suspend fun saveWaiting(waiting: Map<String, Long>) =
            db.photoDao().replaceWaiting(waiting.map { PhotoWaitingEntity(it.key, it.value) })
    }

    private inner class MetaCursors : SyncCursorStore {
        override suspend fun load(): SyncCursor? = meta.observe(MetaKey.SYNC_CURSOR).first()?.let(::SyncCursor)
        override suspend fun save(cursor: SyncCursor) = meta.set(MetaKey.SYNC_CURSOR, cursor.value)
    }
}
