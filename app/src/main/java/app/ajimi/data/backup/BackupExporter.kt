package app.ajimi.data.backup

import android.content.Context
import android.net.Uri
import app.ajimi.data.journal.RoomJournalPersistence
import app.ajimi.data.local.BackupDao
import app.ajimi.data.local.JournalEntryEntity
import app.ajimi.data.local.PhotoDao
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.domain.backup.Backup
import app.ajimi.domain.backup.BackupManifest
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

data class BackupExport(val entries: Int, val photos: Int, val restaurants: Int, val visits: Int)

/** Écrit la sauvegarde du carnet (voir [Backup]) dans le fichier choisi par l'utilisateur. */
class BackupExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dao: BackupDao,
    private val photoDao: PhotoDao,
    private val photoFiles: LocalPhotoFiles,
    private val observeStatus: ObserveNotebookStatus,
) {
    suspend fun export(target: Uri, now: Long = System.currentTimeMillis()): BackupExport = withContext(Dispatchers.IO) {
        val status = observeStatus().first() as? NotebookStatus.Configured ?: error("Carnet pas encore configuré")
        val photos = photoDao.referencedHashes().filter(photoFiles::exists).sorted()
        val entries = dao.journalCount()
        val restaurants = dao.restaurants()
        val visits = dao.visits()
        val csv = BackupCsv(dao.members(), restaurants, visits, dao.dishes(), dao.ratings())

        val output = context.contentResolver.openOutputStream(target, "wt") ?: error("Fichier inaccessible")
        var written = 0
        ZipOutputStream(output.buffered()).use { zip ->
            fun text(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            text(Backup.MANIFEST, Backup.encodeManifest(BackupManifest(notebookId = status.notebookId, createdAt = now, entries = entries, photos = photos.size)))

            zip.putNextEntry(ZipEntry(Backup.JOURNAL))
            var hlc = ""
            var id = ""
            while (true) {
                val page = dao.journalAfter(hlc, id, PAGE)
                if (page.isEmpty()) break
                for (row in page) {
                    zip.write((Backup.encodeEntry(row.toEntry()) + "\n").toByteArray(Charsets.UTF_8))
                    written++
                }
                hlc = page.last().hlc
                id = page.last().id
            }
            zip.closeEntry()

            for (sha in photos) {
                val bytes = photoFiles.read(sha) ?: continue
                zip.putNextEntry(ZipEntry(Backup.PHOTOS_DIR + sha + Backup.PHOTO_EXTENSION))
                zip.write(bytes)
                zip.closeEntry()
            }
            text("restaurants.csv", csv.restaurants())
            text("visites.csv", csv.visits())
            text("plats.csv", csv.dishes())
        }
        BackupExport(written, photos.size, restaurants.size, visits.size)
    }

    private fun JournalEntryEntity.toEntry() = JournalEntry(
        id = id,
        notebookId = notebookId,
        authorId = authorId,
        hlc = hlc,
        schemaVersion = schemaVersion,
        entityType = entityType,
        entityId = entityId,
        fields = RoomJournalPersistence.JSON.decodeFromString(JsonObject.serializer(), fields),
    )

    companion object {
        const val PAGE = 500
    }
}
