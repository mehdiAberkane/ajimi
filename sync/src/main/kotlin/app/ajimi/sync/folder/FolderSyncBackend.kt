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
 * Le curseur est la liste des fichiers déjà lus : un fichier arrivé en retard (l'outil de synchro ne
 * garantit aucun ordre) est quand même lu au passage suivant.
 */
class FolderSyncBackend(private val store: FileStore, private val notebookId: String) : SyncBackend {

    init {
        require(FileStore.isSafe(notebookId)) { "Identifiant de carnet invalide" }
    }

    private val root = listOf(ROOT, notebookId)
    private val journalDir = root + JOURNAL
    private val photosDir = root + PHOTOS

    override suspend fun push(envelopes: List<SyncEnvelope>): Set<String> {
        envelopes.groupBy { it.authorId }.forEach { (author, batch) ->
            val sorted = batch.sortedBy { it.hlc }
            val bytes = JSON.encodeToString(ListSerializer(WireEnvelope.serializer()), sorted.map(WireEnvelope::of)).encodeToByteArray()
            write(journalDir + author, sorted.first().hlc, bytes)
        }
        return emptySet()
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
        val seen = since?.value?.split('\n')?.filter(String::isNotEmpty)?.toMutableSet() ?: mutableSetOf()
        val received = mutableListOf<SyncEnvelope>()
        var more = false
        authors@ for (author in store.list(journalDir).filter(FileStore::isSafe).sorted()) {
            val files = store.list(journalDir + author).filter { FileStore.isSafe(it) && it.endsWith(EXTENSION) }
            for (file in files.sorted()) {
                val key = "$author/$file"
                if (key in seen) continue
                // Page pleine : ce lot sera lu au prochain appel, la position sauvée entre les deux (AJI-48).
                if (received.size >= max) {
                    more = true
                    break@authors
                }
                val envelopes = readBatch(journalDir + author + file) ?: continue
                received += envelopes.filter { it.notebookId == notebookId }
                seen += key
            }
        }
        return PullResult(received.sortedBy { it.hlc }, SyncCursor(seen.sorted().joinToString("\n")), more = more)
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
        const val MAX_ENVELOPES_PER_BATCH = 5_000
        const val MAX_PHOTO_BYTES = 20L * 1024 * 1024
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
