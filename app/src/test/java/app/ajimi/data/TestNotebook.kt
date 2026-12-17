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
import app.ajimi.data.sync.SyncRunner
import app.ajimi.data.sync.SyncTransports
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.ObserveNotebookStatus
import org.robolectric.RuntimeEnvironment
import java.nio.file.Files

/** Un téléphone de test : vraie base Room en mémoire, vraies classes de l'app autour. */
class TestNotebook(val notebookId: String, val memberId: String) : AutoCloseable {
    private val context: Context = RuntimeEnvironment.getApplication()
    val db = Room.inMemoryDatabaseBuilder(context, AjimiDatabase::class.java).build()
    val photos = LocalPhotoFiles(Files.createTempDirectory("ajimi-photos").toFile())
    val persistence = RoomJournalPersistence(db)
    val meta = RoomAppMetaRepository(db.appMetaDao())
    private val status = ObserveNotebookStatus(meta)
    var syncRequests = 0
        private set
    val session = NotebookSession(db, persistence, status) { syncRequests++ }
    val exporter = BackupExporter(context, db.backupDao(), db.photoDao(), photos, status)
    val importer = BackupImporter(context, session, photos, status)

    fun syncRunner(transports: SyncTransports) = SyncRunner(
        context, db, meta, session, status, photos,
        ChangeNotifier(
            context,
            db,
        ),
        CuisineRepository(db.cuisineDao(), session), transports,
    )

    suspend fun start() = apply {
        meta.set(MetaKey.NOTEBOOK_ID, notebookId)
        meta.set(MetaKey.MEMBER_ID, memberId)
    }

    override fun close() = db.close()
}
