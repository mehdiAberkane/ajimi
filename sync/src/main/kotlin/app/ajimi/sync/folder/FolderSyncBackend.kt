package app.ajimi.sync.folder

import app.ajimi.sync.PullResult
import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * Synchro V1 par un dossier partagé (Syncthing, Nextcloud…) :
 *
 * ```
 * ajimi/<carnet>/journal/<membre>/<hlc>.json   lots d'entrées, écrits seulement par leur membre
 * ajimi/<carnet>/photos/<sha256>.webp          photos, nommées par leur empreinte
 * ```
 *
 * Chaque membre n'écrit que dans son propre dossier et chaque lot porte l'horloge de sa première
 * entrée : deux téléphones n'écrivent jamais le même fichier. Les copies de conflit ou les doublons
 * créés par l'outil de synchro sont lus comme les autres : les entrées déjà reçues sont ignorées
 * plus loin, par leur identifiant.
 *
 * Le curseur dit quels fichiers ont été lus ([FolderPosition]) : un fichier arrivé en retard (l'outil de
 * synchro ne garantit aucun ordre) est quand même lu au passage suivant.
 */
class FolderSyncBackend internal constructor(private val store: FileStore, private val notebookId: String, private val maxFiles: Int) :
    SyncBackend {

    constructor(store: FileStore, notebookId: String) : this(store, notebookId, MAX_FILES)

    init {
        require(FileStore.isSafe(notebookId)) { "Identifiant de carnet invalide" }
    }

    private val root = listOf(ROOT, notebookId)
    private val journalDir = root + JOURNAL
    private val photosDir = root + PHOTOS

    override suspend fun push(envelopes: List<SyncEnvelope>): Set<String> {
        val held = mutableSetOf<String>()
        envelopes.groupBy { it.authorId }.forEach { (author, batch) ->
            var firstHlc = ""
            val pending = mutableListOf<String>()
            var bytes = 0
            suspend fun flush() {
                if (pending.isNotEmpty()) write(journalDir + author, firstHlc, pending.joinToString(",", "[", "]").encodeToByteArray())
                pending.clear()
                bytes = 0
            }
            for (envelope in batch.sortedBy { it.hlc }) {
                val text = JSON.encodeToString(WireEnvelope.serializer(), WireEnvelope.of(envelope))
                val size = text.encodeToByteArray().size + 1
                // Au-delà de ce que [readBatch] accepte, personne ne le lirait jamais (AJI-120).
                if (size >= MAX_BATCH_BYTES) {
                    held += envelope.id
                    continue
                }
                if (bytes + size > TARGET_BATCH_BYTES || pending.size == MAX_ENVELOPES_PER_BATCH) flush()
                if (pending.isEmpty()) firstHlc = envelope.hlc
                pending += text
                bytes += size
            }
            flush()
        }
        return held
    }

    /**
     * Ne remplace jamais un lot différent qui commence par la même entrée : lors d'un renvoi (retour au dossier,
     * restauration), les lots sont coupés autrement, et l'ancien peut contenir des entrées que ce téléphone n'a pas.
     */
    private suspend fun write(dir: List<String>, firstHlc: String, bytes: ByteArray) {
        val path = dir + (firstHlc + EXTENSION)
        if (!store.exists(path)) return store.write(path, bytes)
        val same = try {
            store.read(path, MAX_BATCH_BYTES).contentEquals(bytes)
        } catch (_: IOException) {
            false
        }
        if (!same) store.write(dir + "$firstHlc-${Sha256.of(bytes).take(16)}$EXTENSION", bytes)
    }

    override suspend fun pull(since: SyncCursor?): PullResult = pull(since, Int.MAX_VALUE)

    override suspend fun pull(since: SyncCursor?, max: Int): PullResult {
        var position = FolderPosition.parse(since?.value)
        val authors = store.list(journalDir).filter(FileStore::isSafe).sorted()
        // Un dossier vide d'un coup est un dossier pas encore remonté : on garde ce qu'on sait.
        if (authors.isNotEmpty()) position = position.only(authors.toSet())
        val received = mutableListOf<SyncEnvelope>()
        var more = false
        for (author in authors) {
            val files = store.list(journalDir + author).filter { FileStore.isSafe(it) && it.endsWith(EXTENSION) }
                .sorted().takeLast(maxFiles)
            if (files.isEmpty()) continue
            val read = position.read(author, files).toMutableSet()
            for (file in files) {
                if (file in read) continue
                // Page pleine : ce lot sera lu au prochain appel, la position sauvée entre les deux (AJI-48).
                if (received.size >= max) {
                    more = true
                    break
                }
                val envelopes = readBatch(journalDir + author + file) ?: continue
                received += envelopes.filter { it.notebookId == notebookId }
                read += file
            }
            position = position.with(author, files, read)
            if (more) break
        }
        return PullResult(received.sortedBy { it.hlc }, SyncCursor(position.encode()), more = more)
    }

    /** Un lot illisible (en cours de copie, abîmé) n'est pas marqué comme lu : il sera relu plus tard. */
    private suspend fun readBatch(path: List<String>): List<SyncEnvelope>? = try {
        val bytes = store.read(path, MAX_BATCH_BYTES) ?: return null
        JSON.decodeFromString(ListSerializer(WireEnvelope.serializer()), bytes.decodeToString())
            .take(MAX_ENVELOPES_PER_BATCH)
            .map(WireEnvelope::toEnvelope)
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    override suspend fun putPhoto(sha256: String, bytes: ByteArray) {
        Sha256.requireMatches(sha256, bytes)
        val path = photosDir + (sha256 + PHOTO_EXTENSION)
        if (!store.exists(path)) store.write(path, bytes)
    }

    override suspend fun getPhoto(sha256: String): ByteArray? {
        if (!Sha256.isValid(sha256)) return null
        val bytes = try {
            store.read(photosDir + (sha256 + PHOTO_EXTENSION), MAX_PHOTO_BYTES)
        } catch (_: IOException) {
            null
        } ?: return null
        // Une photo abîmée ou remplacée dans le dossier est ignorée.
        return bytes.takeIf { Sha256.of(it) == sha256 }
    }

    override suspend fun photos(): Set<String> = store.list(photosDir)
        .filter { it.endsWith(PHOTO_EXTENSION) }
        .map { it.removeSuffix(PHOTO_EXTENSION) }
        .filter(Sha256::isValid)
        .toSet()

    override suspend fun deletePhoto(sha256: String) {
        require(Sha256.isValid(sha256)) { "Empreinte SHA-256 mal formée" }
        store.delete(photosDir + (sha256 + PHOTO_EXTENSION))
    }

    @Serializable
    private data class WireEnvelope(
        val id: String,
        val notebookId: String,
        val authorId: String,
        val hlc: String,
        val schemaVersion: Int,
        val body: String,
    ) {
        fun toEnvelope() = SyncEnvelope(id, notebookId, authorId, hlc, schemaVersion, body)

        companion object {
            fun of(e: SyncEnvelope) = WireEnvelope(e.id, e.notebookId, e.authorId, e.hlc, e.schemaVersion, e.body)
        }
    }

    companion object {
        const val ROOT = "ajimi"
        const val JOURNAL = "journal"
        const val PHOTOS = "photos"
        const val EXTENSION = ".json"
        const val PHOTO_EXTENSION = ".webp"
        const val MAX_BATCH_BYTES = 4L * 1024 * 1024

        /** Ce que l'on écrit au plus, loin sous ce que l'on accepte de lire. */
        const val TARGET_BATCH_BYTES = 2 * 1024 * 1024

        /** Les lots lus au plus par auteur, les plus récents : dix par jour pendant cinq ans. */
        const val MAX_FILES = 20_000
        const val MAX_ENVELOPES_PER_BATCH = 5_000
        const val MAX_PHOTO_BYTES = 20L * 1024 * 1024
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
