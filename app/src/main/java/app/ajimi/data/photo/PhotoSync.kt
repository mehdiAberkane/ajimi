package app.ajimi.data.photo

import app.ajimi.sync.PhotoRefusedException
import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.crypto.NewerCipherFormatException

/** Ce que le carnet local sait des photos. */
interface PhotoIndex {
    /** Les empreintes des photos du carnet : ni retirées, ni d'une visite ou d'un resto supprimé. */
    suspend fun referenced(): List<String>

    /** Les empreintes connues du carnet dont plus aucune photo ne se sert. */
    suspend fun removed(): List<String>

    /** Les fichiers en attente d'effacement, et depuis quand (horloge de ce téléphone). */
    suspend fun waiting(): Map<String, Long>
    suspend fun saveWaiting(waiting: Map<String, Long>)
}

data class PhotoSyncReport(
    val uploaded: Int,
    val downloaded: Int,
    val missing: Int,
    val removed: Int = 0,
    val refused: Int = 0,
    val newer: Int = 0,
)

/**
 * Après le journal, les photos : on envoie celles d'ici que le transport n'a pas, on récupère celles des autres membres
 * qui manquent ici, et on efface du transport celles qui ne servent plus depuis assez longtemps ([PhotoCleanup]).
 * Une photo d'un autre membre peut arriver après sa fiche : elle reste « manquante » jusqu'à une prochaine synchro.
 *
 * On part de ce que le transport contient vraiment : un nouveau dossier reçoit toutes les photos, et une photo effacée
 * alors qu'elle sert encore est remise par le premier téléphone qui l'a gardée.
 */
class PhotoSync(
    private val backend: SyncBackend,
    private val files: LocalPhotoFiles,
    private val index: PhotoIndex,
    private val cleanup: PhotoCleanup,
    private val maxPerRun: Int = 50,
) {
    suspend fun run(now: Long): PhotoSyncReport {
        val referenced = index.referenced().filter(Sha256::isValid).distinct()
        val remote = backend.photos()

        var sent = 0
        var refused = 0
        for (sha in referenced) {
            if (sent >= maxPerRun) break
            if (sha in remote) continue
            val bytes = files.read(sha) ?: continue
            try {
                backend.putPhoto(sha, bytes)
                sent++
            } catch (_: PhotoRefusedException) {
                // Trop grosse pour ce transport : elle reste sur ce téléphone et ne retient pas les autres.
                refused++
            }
        }

        var received = 0
        var missing = 0
        var newer = 0
        for (sha in referenced) {
            if (files.exists(sha)) continue
            val bytes = try {
                if (sha in remote && received < maxPerRun) backend.getPhoto(sha) else null
            } catch (_: NewerCipherFormatException) {
                // Une photo d'une version plus récente n'arrête pas les autres ; elle arrivera après une mise à jour (AJI-84).
                newer++
                null
            }
            if (bytes != null && Sha256.of(bytes) == sha) {
                files.write(sha, bytes)
                received++
            } else {
                missing++
            }
        }

        val removable = cleanup.removableFromTransport(now).filter { it in remote }
        removable.forEach { backend.deletePhoto(it) }
        return PhotoSyncReport(sent, received, missing, removable.size, refused, newer)
    }
}
