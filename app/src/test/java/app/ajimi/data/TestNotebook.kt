package app.ajimi.data

import android.content.Context
import androidx.room.Room
import app.ajimi.data.backup.BackupExporter
import app.ajimi.data.backup.BackupImporter
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.journal.RoomJournalPersistence
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.notify.ChangeNotifier
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.sync.KnownEntries
import app.ajimi.data.sync.SyncRunner
import app.ajimi.data.sync.SyncTransport
import app.ajimi.data.sync.SyncTransports
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.FirebaseInvitation
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.robolectric.RuntimeEnvironment
import java.nio.file.Files

/** Aucune synchro configurée. Les tests en remplacent ce qu'il leur faut. */
open class NoTransports : SyncTransports {
    override suspend fun current(notebook: NotebookStatus.Configured): SyncTransport? = null
    override suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) = Unit
    override suspend fun joinFirebase(notebookId: String, invitation: FirebaseInvitation, known: KnownEntries?) = Unit
    override suspend fun isLinkedToFirebase(notebookId: String) = false
    override suspend fun firebaseAccess(notebookId: String): String? = null
    override suspend fun recoverFirebase(notebook: NotebookStatus.Configured, access: String, known: KnownEntries?) = Unit
    override suspend fun eraseFirebase(notebookId: String) = Unit
}

/** Un téléphone de test : vraie base Room en mémoire, vraies classes de l'app autour. */
class TestNotebook(val notebookId: String, val memberId: String) : AutoCloseable {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val queries = SupervisorJob()
    val db = Room.inMemoryDatabaseBuilder(context, AjimiDatabase::class.java).setQueryCoroutineContext(Dispatchers.IO + queries).build()
    val photos = LocalPhotoFiles(Files.createTempDirectory("ajimi-photos").toFile())
    val persistence = RoomJournalPersistence(db)
    val meta = RoomAppMetaRepository(db.appMetaDao())
    private val status = ObserveNotebookStatus(meta)
    var syncRequests = 0
        private set
    val session = NotebookSession(db, persistence, status) { syncRequests++ }

    /** La même base après un redémarrage de l'app. */
    fun newSession() = NotebookSession(db, persistence, status) { syncRequests++ }
    private var runner: SyncRunner = syncRunner(NoTransports())
    val exporter get() = BackupExporter(context, db, photos, status, runner)
    val importer get() = BackupImporter(context, session, photos, status, meta, runner)

    /** Le même, qui accepte de lire bien moins. */
    fun boundedImporter(
        maxFiles: Int = 1_000,
        maxJournalBytes: Long = 1_000_000,
        maxPhotosBytes: Long = 1_000_000,
        freeBytes: Long = Long.MAX_VALUE,
    ) = BackupImporter(context, session, photos, status, meta, runner, maxFiles, maxJournalBytes, maxPhotosBytes) { freeBytes }

    fun syncRunner(transports: SyncTransports): SyncRunner = SyncRunner(
        context, db, meta, session, status, photos,
        ChangeNotifier(
            context,
            db,
        ),
        CuisineRepository(db.cuisineDao(), session), DuplicateRepository(db.duplicateDao(), db.restaurantDao(), session), transports,
    ).also { runner = it }

    suspend fun start() = apply {
        meta.set(MetaKey.NOTEBOOK_ID, notebookId)
        meta.set(MetaKey.MEMBER_ID, memberId)
    }

    /** Attend la fin des lectures en cours : sur une base fermée, leur erreur ferait échouer le test suivant. */
    override fun close() {
        runBlocking { withTimeout(10_000) { queries.cancelAndJoin() } }
        db.close()
    }
}
