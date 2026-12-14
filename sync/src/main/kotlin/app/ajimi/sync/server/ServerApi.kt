package app.ajimi.sync.server

import app.ajimi.sync.SyncEnvelope
import kotlinx.serialization.Serializable

/**
 * Le contrat HTTP entre l'appli et le serveur de synchro, partagé par les deux côtés.
 *
 * Toutes les requêtes (sauf [HEALTH]) portent `Authorization: Bearer <jeton>` : le jeton désigne un
 * membre d'un carnet, et le serveur en déduit le carnet. Aucun identifiant n'apparaît dans les adresses.
 *
 * - `POST` [JOURNAL] : une liste de [WireEnvelope] ; idempotent (même id, ignorée).
 * - `GET` [JOURNAL]`?since=<curseur>&limit=<n>` : une [PullPage].
 * - `PUT` / `GET` [PHOTOS]`/<sha256>` : les octets de la photo.
 * - `DELETE` [PHOTOS]`/<sha256>` : efface la photo ; idempotent. Le serveur ne lit pas le journal : c'est
 *   à l'appli de savoir que plus rien ne s'en sert.
 * - `GET` [PHOTOS] : la liste JSON des empreintes présentes.
 */
object ServerApi {
    const val HEALTH = "/health"
    const val JOURNAL = "/v1/journal"
    const val PHOTOS = "/v1/photos"

    const val MAX_BATCH_BYTES = 4L * 1024 * 1024
    const val MAX_ENVELOPES_PER_BATCH = 5_000
    const val MAX_BODY_CHARS = 256 * 1024
    const val MAX_PHOTO_BYTES = 20L * 1024 * 1024
    const val DEFAULT_PAGE = 1_000
    const val MAX_PAGE = 5_000
}

@Serializable
data class WireEnvelope(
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

/** Une page du journal ; [more] dit s'il faut redemander tout de suite avec [cursor]. */
@Serializable
data class PullPage(val envelopes: List<WireEnvelope>, val cursor: String, val more: Boolean)
