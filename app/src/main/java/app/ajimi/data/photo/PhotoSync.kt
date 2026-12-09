package app.ajimi.data.photo

import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncBackend

/** Ce que la synchro des photos sait du carnet local. */
interface PhotoIndex {
    /** Les empreintes des photos actives du carnet. */
    suspend fun referenced(): List<String>
    suspend fun uploaded(): Set<String>
    suspend fun markUploaded(sha256: String)
}

data class PhotoSyncReport(val uploaded: Int, val downloaded: Int, val missing: Int)

/**
 * Après le journal, les photos : on envoie celles d'ici que le transport n'a pas encore,
 * on récupère celles des autres membres qui manquent ici. Une photo d'un autre membre peut arriver
 * après sa fiche : elle reste « manquante » jusqu'à une prochaine synchro.
 */
class PhotoSync(
    private val backend: SyncBackend,
    private val files: LocalPhotoFiles,
    private val index: PhotoIndex,
    private val maxPerRun: Int = 50,
) {
    suspend fun run(): PhotoSyncReport {
        val referenced = index.referenced().filter(Sha256::isValid).distinct()
        val uploaded = index.uploaded()

        var sent = 0
        for (sha in referenced) {
            if (sent >= maxPerRun) break
            if (sha in uploaded) continue
            val bytes = files.read(sha) ?: continue
            backend.putPhoto(sha, bytes)
            index.markUploaded(sha)
            sent++
        }

        var received = 0
        var missing = 0
        for (sha in referenced) {
            if (files.exists(sha)) continue
            if (received >= maxPerRun) {
                missing++
                continue
            }
            val bytes = backend.getPhoto(sha)
            if (bytes != null && Sha256.of(bytes) == sha) {
                files.write(sha, bytes)
                // Reçue du transport : inutile de la renvoyer.
                index.markUploaded(sha)
                received++
            } else {
                missing++
            }
        }
        return PhotoSyncReport(sent, received, missing)
    }
}
