package app.ajimi.data.backup

import android.content.Context
import android.net.Uri
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.sync.OnlineRestore
import app.ajimi.data.sync.SyncRunner
import app.ajimi.data.takeout.TakeoutFiles.Companion.readAtMost
import app.ajimi.domain.backup.Backup
import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.journal.applyAll
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.crypto.NewerCipherFormatException
import app.ajimi.sync.crypto.PassphraseFile
import app.ajimi.sync.crypto.SealedFileException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject

sealed interface BackupRestore {
    /** @param online ce qu'est devenu l'accès au carnet en ligne, ou `null` si la sauvegarde n'y change rien. */
    data class Done(
        val applied: Int,
        val duplicates: Int,
        val rejected: Int,
        val photos: Int,
        val badPhotos: Int,
        val online: OnlineRestore? = null,
    ) : BackupRestore

    /** Ce n'est pas une sauvegarde Ajimi lisible. */
    data object NotABackup : BackupRestore

    /** La sauvegarde est celle d'un autre carnet : il faut d'abord le rejoindre. */
    data object OtherNotebook : BackupRestore

    /** Ce téléphone n'a pas de carnet, et cette ancienne sauvegarde ne dit pas à quel membre elle est. */
    data object UnknownMember : BackupRestore

    /** Le fichier est chiffré. [wrong] : la phrase donnée ne l'ouvre pas. */
    data class NeedsPassphrase(val wrong: Boolean) : BackupRestore

    /** Coupé ou modifié depuis son écriture : rien n'a été restauré. */
    data object Damaged : BackupRestore

    data object NewerVersion : BackupRestore
}

/**
 * Restaure une sauvegarde dans le carnet de ce téléphone : rejoue son journal par le même chemin que la synchro
 * (mêmes contrôles, doublons ignorés), puis remet les photos dont l'empreinte est juste.
 * Une sauvegarde chiffrée est d'abord lue et vérifiée en entier : abîmée, elle ne touche pas au carnet.
 *
 * Sur un téléphone sans carnet, celui de la sauvegarde devient le sien, au nom du membre qui l'a faite (AJI-81). Chiffrée,
 * elle lui rend aussi l'accès au carnet en ligne.
 *
 * Les entrées restaurées sont renvoyées à la synchro, pour le cas où le dossier partagé les aurait perdues.
 */
class BackupImporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val session: NotebookSession,
    private val photoFiles: LocalPhotoFiles,
    private val observeStatus: ObserveNotebookStatus,
    private val meta: AppMetaRepository,
    private val sync: SyncRunner,
) {
    /** @param onProgress appelé avec le nombre d'entrées du journal traitées. */
    suspend fun restore(source: Uri, passphrase: String?, onProgress: (Int) -> Unit): BackupRestore = withContext(Dispatchers.IO) {
        try {
            val header = open(source).use(PassphraseFile::readHeader)
            val lock = header?.let { it.unlock(passphrase ?: return@withContext BackupRestore.NeedsPassphrase(wrong = false)) }
            if (lock != null) verify(decrypted(source, lock))
            val input = if (lock != null) decrypted(source, lock) else open(source)
            session.quietly { ZipInputStream(input).use { read(it, sealed = lock != null, onProgress) } }
        } catch (e: SealedFileException) {
            if (e.atStart) BackupRestore.NeedsPassphrase(wrong = true) else BackupRestore.Damaged
        } catch (_: NewerCipherFormatException) {
            BackupRestore.NewerVersion
        }
    }

    private fun open(source: Uri): InputStream =
        context.contentResolver.openInputStream(source)?.buffered() ?: throw IOException("Fichier inaccessible")

    private fun decrypted(source: Uri, lock: PassphraseFile): InputStream = lock.open(open(source).also(PassphraseFile::readHeader))

    private fun verify(input: InputStream) = input.use {
        val buffer = ByteArray(64 * 1024)
        while (it.read(buffer) >= 0) Unit
    }

    private suspend fun read(zip: ZipInputStream, sealed: Boolean, onProgress: (Int) -> Unit): BackupRestore {
        // Le manifeste vient en premier : on sait de quel carnet il s'agit avant d'appliquer quoi que ce soit.
        val first = runCatching { zip.nextEntry }.getOrNull() ?: return BackupRestore.NotABackup
        if (first.name != Backup.MANIFEST) return BackupRestore.NotABackup
        val manifest = zip.readAtMost(Backup.MAX_MANIFEST_BYTES)?.toString(Charsets.UTF_8)?.let(Backup::decodeManifest)
            ?: return BackupRestore.NotABackup
        when (val status = observeStatus().first()) {
            is NotebookStatus.Configured -> if (manifest.notebookId != status.notebookId) return BackupRestore.OtherNotebook
            NotebookStatus.NotConfigured -> {
                val memberId = manifest.memberId ?: return BackupRestore.UnknownMember
                if (!UuidV7.isValid(manifest.notebookId) || !UuidV7.isValid(memberId)) return BackupRestore.NotABackup
                meta.set(MetaKey.MEMBER_ID, memberId)
                meta.set(MetaKey.NOTEBOOK_ID, manifest.notebookId)
            }
        }

        val parts = session.parts()
        var applied = 0
        var duplicates = 0
        var rejected = 0
        var photos = 0
        var badPhotos = 0
        var access: String? = null
        var seen = 1
        while (true) {
            val entry = zip.nextEntry ?: break
            if (++seen > Backup.MAX_ZIP_ENTRIES) break
            if (entry.isDirectory) continue
            when {
                entry.name == Backup.JOURNAL -> {
                    // Par lots, une transaction chacun (AJI-48). Une restauration coupée garde les lots finis :
                    // la relancer saute les entrées déjà là, comptées en double.
                    val batch = mutableListOf<JournalEntry>()
                    suspend fun flush() {
                        parts.applier.applyAll(batch, fromRemote = false).forEachIndexed { i, outcome ->
                            // L'horloge n'avance qu'après une entrée acceptée (AJI-40).
                            if (outcome != ApplyOutcome.REJECTED) Hlc.parse(batch[i].hlc)?.let(parts.clock::receive)
                            when (outcome) {
                                ApplyOutcome.APPLIED, ApplyOutcome.DEFERRED -> applied++
                                ApplyOutcome.DUPLICATE -> duplicates++
                                ApplyOutcome.REJECTED -> rejected++
                            }
                        }
                        batch.clear()
                        onProgress(applied + duplicates + rejected)
                    }
                    lines(zip) { line ->
                        val journalEntry = line?.let(Backup::decodeEntry)
                        if (journalEntry == null) rejected++ else batch += journalEntry
                        if (batch.size >= BATCH_SIZE) flush()
                    }
                    flush()
                }
                // En clair, n'importe qui a pu l'écrire : elle relierait ce téléphone au projet d'un autre.
                entry.name == Backup.ONLINE -> if (sealed) access = zip.readAtMost(Backup.MAX_ONLINE_BYTES)?.toString(Charsets.UTF_8)
                else -> {
                    val sha = Backup.photoHash(entry.name) ?: continue
                    val bytes = zip.readAtMost(Backup.MAX_PHOTO_BYTES)
                    val ok = bytes != null && runCatching { photoFiles.write(sha, bytes) }.isSuccess
                    if (ok) photos++ else badPhotos++
                }
            }
        }
        val online = access?.let { sync.recover(manifest.memberId, it) }
        return BackupRestore.Done(applied, duplicates, rejected, photos, badPhotos, online)
    }

    /**
     * Les lignes du journal, le tout borné à [Backup.MAX_JOURNAL_BYTES].
     * Une ligne trop longue n'est pas gardée en mémoire : elle arrive comme `null`, et compte comme refusée.
     */
    private suspend fun lines(input: InputStream, onLine: suspend (String?) -> Unit) {
        val bytes = ByteArrayOutputStream()
        var tooLong = false
        var total = 0L
        val buffer = ByteArray(16 * 1024)
        suspend fun flush() {
            if (tooLong) {
                onLine(null)
            } else if (bytes.size() > 0) {
                onLine(bytes.toString(Charsets.UTF_8.name()))
            }
            bytes.reset()
            tooLong = false
        }
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > Backup.MAX_JOURNAL_BYTES) break
            for (i in 0 until n) {
                val b = buffer[i]
                when {
                    b == NEWLINE -> flush()
                    tooLong -> Unit
                    bytes.size() >= MAX_LINE_BYTES -> {
                        tooLong = true
                        bytes.reset()
                    }
                    else -> bytes.write(b.toInt())
                }
            }
        }
        flush()
    }

    private companion object {
        const val NEWLINE = '\n'.code.toByte()

        /** Un caractère fait au plus 4 octets en UTF-8 ; [Backup.decodeEntry] vérifie ensuite en caractères. */
        const val MAX_LINE_BYTES = Backup.MAX_LINE_CHARS * 4

        /** Entrées appliquées dans une même transaction. */
        const val BATCH_SIZE = 500
    }
}
