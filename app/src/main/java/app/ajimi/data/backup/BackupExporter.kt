package app.ajimi.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.ajimi.data.journal.RoomJournalPersistence.Companion.toEntry
import app.ajimi.data.local.BackupDao
import app.ajimi.data.local.PhotoDao
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.sync.SyncRunner
import app.ajimi.domain.backup.Backup
import app.ajimi.domain.backup.BackupManifest
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.crypto.PassphraseFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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
    private val sync: SyncRunner,
) {
    /** @param passphrase pour chiffrer le fichier, ou `null` pour un zip lisible par tous. */
    suspend fun export(target: Uri, passphrase: String?, now: Long = System.currentTimeMillis()): BackupExport =
        withContext(Dispatchers.IO) { write(target, passphrase?.let(PassphraseFile::create), now) }

    /** @param lock chiffre le fichier, ou `null` pour un zip lisible par tous. */
    internal suspend fun write(target: Uri, lock: PassphraseFile?, now: Long): BackupExport = withContext(Dispatchers.IO) {
        val status = observeStatus().first() as? NotebookStatus.Configured ?: error("Carnet pas encore configuré")
        val photos = photoDao.referencedHashes().filter(photoFiles::exists).sorted()
        val entries = dao.journalCount()
        val restaurants = dao.restaurants()
        val visits = dao.visits()
        val csv = BackupCsv(dao.members(), restaurants, visits, dao.dishes(), dao.ratings(), dao.opinions())

        // L'accès au carnet en ligne, jamais dans un fichier que tout le monde peut lire.
        val online = if (lock != null) sync.firebaseAccess() else null
        val file = context.contentResolver.openOutputStream(target, "wt") ?: error("Fichier inaccessible")
        var written = 0
        try {
            val output = file.buffered().let { lock?.seal(it) ?: it }
            ZipOutputStream(output).use { zip ->
                fun text(name: String, content: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                text(
                    Backup.MANIFEST,
                    Backup.encodeManifest(
                        BackupManifest(
                            notebookId = status.notebookId,
                            createdAt = now,
                            entries = entries,
                            photos = photos.size,
                            memberId = status.memberId,
                        ),
                    ),
                )
                online?.let { text(Backup.ONLINE, it) }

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
                    ensureActive()
                    val bytes = photoFiles.read(sha) ?: continue
                    zip.putNextEntry(ZipEntry(Backup.PHOTOS_DIR + sha + Backup.PHOTO_EXTENSION))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                text("restaurants.csv", csv.restaurants())
                text("visites.csv", csv.visits())
                text("plats.csv", csv.dishes())
            }
        } catch (e: Throwable) {
            // Un fichier à moitié écrit passerait pour une sauvegarde.
            delete(target)
            throw e
        }
        BackupExport(written, photos.size, restaurants.size, visits.size)
    }

    /** Efface le fichier que le sélecteur vient de créer, mais jamais une ancienne sauvegarde qu'on y aurait choisie. */
    suspend fun discardIfEmpty(target: Uri) {
        withContext(Dispatchers.IO) {
            val empty = runCatching { context.contentResolver.openInputStream(target)?.use { it.read() < 0 } }.getOrNull()
            if (empty == true) delete(target)
        }
    }

    private fun delete(target: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
    }

    companion object {
        const val PAGE = 500
    }
}
