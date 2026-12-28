package app.ajimi.data.backup

import android.content.Context
import android.net.Uri
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.sync.OnlineRestore
import app.ajimi.data.sync.SyncRunner
import app.ajimi.data.takeout.TakeoutFiles.Companion.readAtMost
import app.ajimi.domain.backup.Backup
import app.ajimi.domain.backup.BackupManifest
import app.ajimi.domain.backup.RestoreChanges
import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.journal.applyAll
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.Sha256
import app.ajimi.sync.crypto.NewerCipherFormatException
import app.ajimi.sync.crypto.PassphraseFile
import app.ajimi.sync.crypto.SealedFileException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.inject.Inject

sealed interface BackupRestore {
    /**
     * @param online ce qu'est devenu l'accès au carnet en ligne, ou `null` si la sauvegarde n'y change rien.
     * @param missingEntries les changements annoncés par la sauvegarde mais pas trouvés dedans (AJI-124).
     * @param missingPhotos de même pour les photos.
     * @param cutShort la sauvegarde dépasse ce que l'app accepte de lire : la fin a été laissée de côté.
     * @param unusedPhotos des photos dont le journal ne parle pas : pas gardées (AJI-125).
     * @param lowSpace le téléphone manquait de place : les photos suivantes n'ont pas été écrites.
     */
    data class Done(
        val applied: Int,
        val duplicates: Int,
        val rejected: Int,
        val photos: Int,
        val badPhotos: Int,
        val online: OnlineRestore? = null,
        val missingEntries: Int = 0,
        val missingPhotos: Int = 0,
        val cutShort: Boolean = false,
        val unusedPhotos: Int = 0,
        val lowSpace: Boolean = false,
    ) : BackupRestore {
        /** Tout ce que la sauvegarde annonce a été lu. */
        val complete get() = missingEntries == 0 && missingPhotos == 0 && !cutShort && !lowSpace
    }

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

    /** En clair, donc peut-être modifiée par un autre, elle changerait ce qui est déjà là : rien n'a encore été fait (AJI-123). */
    data class NeedsConfirmation(val changes: RestoreChanges) : BackupRestore
}

/**
 * Restaure une sauvegarde dans le carnet de ce téléphone : rejoue son journal par le même chemin que la synchro
 * (mêmes contrôles, doublons ignorés), puis remet les photos dont l'empreinte est juste.
 * La sauvegarde est d'abord lue et vérifiée en entier : abîmée ou coupée, elle ne touche pas au carnet.
 *
 * Sur un téléphone sans carnet, celui de la sauvegarde devient le sien, au nom du membre qui l'a faite (AJI-81). Chiffrée,
 * elle lui rend aussi l'accès au carnet en ligne.
 *
 * Les entrées restaurées sont renvoyées à la synchro, pour le cas où le dossier partagé les aurait perdues.
 */
class BackupImporter internal constructor(
    private val context: Context,
    private val session: NotebookSession,
    private val photoFiles: LocalPhotoFiles,
    private val observeStatus: ObserveNotebookStatus,
    private val meta: AppMetaRepository,
    private val sync: SyncRunner,
    private val maxFiles: Int,
    private val maxJournalBytes: Long,
    private val maxPhotosBytes: Long = Backup.MAX_ALL_PHOTOS_BYTES,
    private val freeBytes: () -> Long = { context.filesDir.usableSpace },
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        session: NotebookSession,
        photoFiles: LocalPhotoFiles,
        observeStatus: ObserveNotebookStatus,
        meta: AppMetaRepository,
        sync: SyncRunner,
    ) : this(context, session, photoFiles, observeStatus, meta, sync, Backup.MAX_ZIP_ENTRIES, Backup.MAX_JOURNAL_BYTES)

    /**
     * @param confirmed l'utilisateur a vu ce que la sauvegarde changerait ([BackupRestore.NeedsConfirmation]) et l'accepte.
     * @param onProgress appelé avec le nombre d'entrées du journal traitées.
     */
    suspend fun restore(source: Uri, passphrase: String?, confirmed: Boolean = false, onProgress: (Int) -> Unit): BackupRestore =
        withContext(Dispatchers.IO) {
            try {
                val header = open(source).use(PassphraseFile::readHeader)
                val lock = header?.let { it.unlock(passphrase ?: return@withContext BackupRestore.NeedsPassphrase(wrong = false)) }
                if (lock != null) verify(decrypted(source, lock))
                fun zip() = ZipInputStream(if (lock != null) decrypted(source, lock) else open(source))
                when (val checked = zip().use { check(it, preview = lock == null && !confirmed) }) {
                    is Check.No -> checked.result
                    is Check.Ok -> session.quietly { zip().use { read(it, sealed = lock != null, checked, onProgress) } }
                }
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

    private sealed interface Check {
        /** @param member sur un téléphone sans carnet : l'entrée du membre qui a fait la sauvegarde. */
        data class Ok(val manifest: BackupManifest, val member: JournalEntry?) : Check
        data class No(val result: BackupRestore) : Check
    }

    /**
     * Lit la sauvegarde d'un bout à l'autre sans rien écrire (AJI-122) : coupée, ou d'un autre carnet, elle ne laisse aucune
     * trace. Sur un téléphone sans carnet, il faut aussi que son journal connaisse le membre annoncé.
     * @param preview demande une confirmation si elle change ou supprime quelque chose dans le carnet de ce téléphone.
     */
    private suspend fun check(zip: ZipInputStream, preview: Boolean): Check {
        // Le manifeste vient en premier : on sait de quel carnet il s'agit avant d'appliquer quoi que ce soit.
        val first = runCatching { zip.nextEntry }.getOrNull() ?: return Check.No(BackupRestore.NotABackup)
        if (first.name != Backup.MANIFEST) return Check.No(BackupRestore.NotABackup)
        val manifest = runCatching { zip.readAtMost(Backup.MAX_MANIFEST_BYTES) }.getOrNull()
            ?.toString(Charsets.UTF_8)?.let(Backup::decodeManifest)
            ?: return Check.No(BackupRestore.NotABackup)
        val status = observeStatus().first()
        when (status) {
            is NotebookStatus.Configured -> if (manifest.notebookId != status.notebookId) return Check.No(BackupRestore.OtherNotebook)
            NotebookStatus.NotConfigured -> {
                val memberId = manifest.memberId ?: return Check.No(BackupRestore.UnknownMember)
                if (!UuidV7.isValid(manifest.notebookId) || !UuidV7.isValid(memberId)) return Check.No(BackupRestore.NotABackup)
            }
        }
        val rehearsal = if (preview && status is NotebookStatus.Configured) session.restorePreview(status.notebookId) else null
        var member: JournalEntry? = null
        try {
            contents(zip) { entry ->
                if (entry.name == Backup.JOURNAL) {
                    lines(zip) { line ->
                        val decoded = line?.let(Backup::decodeEntry)
                        if (member == null) member = decoded?.takeIf { it.isMember(manifest) }
                        if (decoded != null) rehearsal?.add(decoded)
                    }
                }
            }
        } catch (_: EOFException) {
            return Check.No(BackupRestore.Damaged)
        } catch (_: ZipException) {
            return Check.No(BackupRestore.Damaged)
        }
        rehearsal?.changes()?.takeIf { !it.onlyAdds }?.let { return Check.No(BackupRestore.NeedsConfirmation(it)) }
        if (status is NotebookStatus.Configured) return Check.Ok(manifest, member = null)
        return member?.let { Check.Ok(manifest, it) } ?: Check.No(BackupRestore.Damaged)
    }

    private fun JournalEntry.isMember(manifest: BackupManifest) =
        entityType == EntityType.MEMBER.wire && entityId == manifest.memberId && notebookId == manifest.notebookId

    /**
     * Les fichiers de l'archive après le manifeste, en nombre borné. Le reste d'un fichier pas lu en entier est sauté.
     * @return faux s'il y en avait trop : la fin n'a pas été lue.
     */
    private suspend fun contents(zip: ZipInputStream, onEntry: suspend (ZipEntry) -> Unit): Boolean {
        var seen = 1
        while (true) {
            val entry = zip.nextEntry ?: return true
            if (++seen > maxFiles) return false
            if (!entry.isDirectory) onEntry(entry)
        }
    }

    /** Le carnet de la sauvegarde devient celui de ce téléphone, avec sa première entrée ou pas du tout. */
    private suspend fun adopt(manifest: BackupManifest, member: JournalEntry): Boolean = session.begin(manifest.notebookId, member) {
        meta.set(MetaKey.MEMBER_ID, manifest.memberId)
        meta.set(MetaKey.NOTEBOOK_ID, manifest.notebookId)
    }

    private suspend fun read(zip: ZipInputStream, sealed: Boolean, checked: Check.Ok, onProgress: (Int) -> Unit): BackupRestore {
        val member = checked.member
        if (member != null && !adopt(checked.manifest, member)) return BackupRestore.Damaged
        // Le manifeste, déjà lu.
        zip.nextEntry
        val parts = session.parts()
        var applied = if (member != null) 1 else 0
        var duplicates = 0
        var rejected = 0
        var access: String? = null
        var lines = 0
        var wholeJournal = true
        val shelf = PhotoShelf()
        val wholeArchive = contents(zip) { entry ->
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
                    wholeJournal = lines(zip) { line ->
                        lines++
                        val journalEntry = line?.let(Backup::decodeEntry)
                        when (journalEntry?.id) {
                            null -> rejected++
                            member?.id -> Unit
                            else -> batch += journalEntry
                        }
                        if (batch.size >= BATCH_SIZE) flush()
                    }
                    flush()
                }
                // En clair, n'importe qui a pu l'écrire : elle relierait ce téléphone au projet d'un autre.
                entry.name == Backup.ONLINE -> if (sealed) access = zip.readAtMost(Backup.MAX_ONLINE_BYTES)?.toString(Charsets.UTF_8)
                else -> {
                    val sha = Backup.photoHash(entry.name) ?: return@contents
                    shelf.take(sha) { zip.readAtMost(Backup.MAX_PHOTO_BYTES) }
                }
            }
        }
        val online = access?.let { sync.recover(checked.manifest.memberId, it) }
        return BackupRestore.Done(
            applied,
            duplicates,
            rejected,
            shelf.kept,
            shelf.bad,
            online,
            missingEntries = (checked.manifest.entries - lines).coerceAtLeast(0),
            missingPhotos = (checked.manifest.photos - shelf.kept - shelf.bad - shelf.unused).coerceAtLeast(0),
            cutShort = !wholeArchive || !wholeJournal || shelf.tooMuch,
            unusedPhotos = shelf.unused,
            lowSpace = shelf.lowSpace,
        )
    }

    /** Les photos de la sauvegarde : seulement celles dont parle le journal, et sans remplir le téléphone (AJI-125). */
    private inner class PhotoShelf {
        var kept = 0
            private set
        var bad = 0
            private set
        var unused = 0
            private set
        var tooMuch = false
            private set
        var lowSpace = false
            private set
        private var written = 0L

        /** Lu à la première photo : l'export les met après le journal, qui est alors appliqué. */
        private var known: Set<String>? = null

        suspend fun take(sha: String, read: () -> ByteArray?) {
            val known = known ?: session.knownPhotos().toSet().also { known = it }
            if (sha !in known) {
                unused++
                return
            }
            if (tooMuch || lowSpace) return
            val bytes = read()
            // Rangée sous l'empreinte calculée ici : le nom lu dans l'archive est comparé, jamais utilisé comme chemin.
            if (bytes == null || Sha256.of(bytes) != sha) {
                bad++
                return
            }
            if (!photoFiles.exists(sha)) {
                tooMuch = written + bytes.size > maxPhotosBytes
                lowSpace = freeBytes() - bytes.size < Backup.MIN_FREE_BYTES
                if (tooMuch || lowSpace) return
                written += bytes.size
            }
            if (runCatching { photoFiles.write(sha, bytes) }.isSuccess) kept++ else bad++
        }
    }

    /**
     * Les lignes du journal, le tout borné à [maxJournalBytes].
     * Une ligne trop longue n'est pas gardée en mémoire : elle arrive comme `null`, et compte comme refusée.
     * @return faux si le journal dépasse cette borne : la fin n'a pas été lue.
     */
    private suspend fun lines(input: InputStream, onLine: suspend (String?) -> Unit): Boolean {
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
            if (total > maxJournalBytes) return false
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
        return true
    }

    private companion object {
        const val NEWLINE = '\n'.code.toByte()

        /** Un caractère fait au plus 4 octets en UTF-8 ; [Backup.decodeEntry] vérifie ensuite en caractères. */
        const val MAX_LINE_BYTES = Backup.MAX_LINE_CHARS * 4

        /** Entrées appliquées dans une même transaction. */
        const val BATCH_SIZE = 500
    }
}
