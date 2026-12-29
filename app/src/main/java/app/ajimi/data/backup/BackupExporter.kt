package app.ajimi.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import app.ajimi.data.journal.RoomJournalPersistence.Companion.toEntry
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.JournalEntryEntity
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.sync.SyncRunner
import app.ajimi.domain.backup.Backup
import app.ajimi.domain.backup.BackupManifest
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.crypto.PassphraseFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

/** @param missingPhotos les photos du carnet que ce téléphone n'a pas encore reçues : elles ne sont pas dans le fichier (AJI-124). */
data class BackupExport(val entries: Int, val photos: Int, val restaurants: Int, val visits: Int, val missingPhotos: Int = 0)

/**
 * Écrit la sauvegarde du carnet (voir [Backup]) dans le fichier choisi par l'utilisateur.
 *
 * Elle est d'abord faite en entier dans le stockage privé, puis copiée et relue (AJI-124) : une ancienne sauvegarde choisie
 * comme cible n'est touchée qu'une fois la nouvelle prête.
 */
class BackupExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val db: AjimiDatabase,
    private val photoFiles: LocalPhotoFiles,
    private val observeStatus: ObserveNotebookStatus,
    private val sync: SyncRunner,
) {
    private val dao = db.backupDao()

    /** @param passphrase pour chiffrer le fichier, ou `null` pour un zip lisible par tous. */
    suspend fun export(target: Uri, passphrase: String?, now: Long = System.currentTimeMillis()): BackupExport =
        withContext(Dispatchers.IO) { write(target, passphrase?.let(PassphraseFile::create), now) }

    /** @param lock chiffre le fichier, ou `null` pour un zip lisible par tous. */
    internal suspend fun write(target: Uri, lock: PassphraseFile?, now: Long): BackupExport = withContext(Dispatchers.IO) {
        val status = observeStatus().first() as? NotebookStatus.Configured ?: error("Carnet pas encore configuré")
        // L'accès au carnet en ligne, jamais dans un fichier que tout le monde peut lire.
        val online = if (lock != null) sync.firebaseAccess() else null
        val draft = draftFile()
        try {
            val export = draft.outputStream().buffered().use { file ->
                ZipOutputStream(lock?.seal(file) ?: file).use { build(it, status, online, now) }
            }
            copy(draft, target)
            export
        } finally {
            draft.delete()
        }
    }

    /** Un export coupé par Android n'a pas pu effacer le sien. */
    private fun draftFile(): File {
        val dir = File(context.cacheDir, "backup").apply { mkdirs() }
        dir.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > STALE_MILLIS }.forEach { it.delete() }
        return File.createTempFile("export", null, dir)
    }

    private suspend fun build(zip: ZipOutputStream, status: NotebookStatus.Configured, online: String?, now: Long): BackupExport {
        fun text(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        // D'un seul tenant : une synchro ou une saisie pendant l'export ne s'y mélange pas (AJI-124).
        val (counts, photos, csv) = db.withTransaction {
            val (present, missing) = db.photoDao().referencedHashes().sorted().partition(photoFiles::exists)
            val restaurants = dao.restaurants()
            val visits = dao.visits()
            val entries = dao.journalCount()
            text(
                Backup.MANIFEST,
                Backup.encodeManifest(
                    BackupManifest(
                        notebookId = status.notebookId,
                        createdAt = now,
                        entries = entries,
                        photos = present.size,
                        memberId = status.memberId,
                    ),
                ),
            )
            online?.let { text(Backup.ONLINE, it) }
            zip.putNextEntry(ZipEntry(Backup.JOURNAL))
            journal { zip.write((Backup.encodeEntry(it.toEntry()) + "\n").toByteArray(Charsets.UTF_8)) }
            zip.closeEntry()
            Triple(
                BackupExport(entries, present.size, restaurants.size, visits.size, missing.size),
                present,
                BackupCsv(dao.members(), restaurants, visits, dao.dishes(), dao.ratings(), dao.opinions(), dao.persons()),
            )
        }
        var lost = 0
        for (sha in photos) {
            currentCoroutineContext().ensureActive()
            val bytes = photoFiles.read(sha)
            if (bytes == null) {
                lost++
                continue
            }
            zip.putNextEntry(ZipEntry(Backup.PHOTOS_DIR + sha + Backup.PHOTO_EXTENSION))
            zip.write(bytes)
            zip.closeEntry()
        }
        text("restaurants.csv", csv.restaurants())
        text("visites.csv", csv.visits())
        text("plats.csv", csv.dishes())
        return counts.copy(photos = counts.photos - lost, missingPhotos = counts.missingPhotos + lost)
    }

    private suspend fun journal(onRow: (JournalEntryEntity) -> Unit) {
        var hlc = ""
        var id = ""
        while (true) {
            val page = dao.journalAfter(hlc, id, PAGE)
            if (page.isEmpty()) return
            page.forEach(onRow)
            hlc = page.last().hlc
            id = page.last().id
        }
    }

    /** Copie [draft] dans [target], puis relit ce qui y est vraiment. */
    private suspend fun copy(draft: File, target: Uri) {
        val file = context.contentResolver.openOutputStream(target, "wt") ?: error("Fichier inaccessible")
        try {
            val expected = file.use { out -> draft.inputStream().use { digest(it, out) } }
            val written = context.contentResolver.openInputStream(target)?.use { digest(it) }
            if (written == null || !written.contentEquals(expected)) throw IOException("La sauvegarde relue est différente")
        } catch (e: Throwable) {
            // Un fichier à moitié écrit passerait pour une sauvegarde.
            delete(target)
            throw e
        }
    }

    /** L'empreinte de tout [input], recopié au passage dans [out]. */
    private suspend fun digest(input: InputStream, out: OutputStream? = null): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) return digest.digest()
            digest.update(buffer, 0, n)
            out?.write(buffer, 0, n)
        }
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
        private const val STALE_MILLIS = 24 * 60 * 60 * 1000L
    }
}
