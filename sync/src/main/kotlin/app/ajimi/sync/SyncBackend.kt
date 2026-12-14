package app.ajimi.sync

/**
 * Une entrée du journal des changements, telle que la transporte la synchro.
 *
 * Le transport ne lit pas [body] : il le stocke et le rend tel quel. Le contenu exact du journal
 * (entité, champs, valeurs) est défini par AJI-2 ; seuls les champs ci-dessous servent à le router
 * et à le ranger, aussi bien dans un dossier partagé que sur le serveur.
 *
 * @param id UUIDv7 de l'entrée, généré sur le téléphone.
 * @param notebookId carnet auquel l'entrée appartient.
 * @param authorId membre qui a fait le changement (une personne, pas un appareil).
 * @param hlc horloge hybride du changement, sous forme triable.
 * @param schemaVersion version du format de [body].
 */
data class SyncEnvelope(
    val id: String,
    val notebookId: String,
    val authorId: String,
    val hlc: String,
    val schemaVersion: Int,
    val body: String,
)

/** Position opaque dans le flux des entrées reçues ; seul le transport qui l'a donnée sait la lire. */
@JvmInline
value class SyncCursor(val value: String)

data class PullResult(val envelopes: List<SyncEnvelope>, val cursor: SyncCursor)

/**
 * Transport de la synchro. Ni la base locale ni l'UI ne savent s'il s'agit d'un dossier ou d'un serveur.
 *
 * Règles communes à toutes les implémentations :
 * - [push] est idempotent : renvoyer une entrée déjà envoyée (même [SyncEnvelope.id]) ne la duplique pas ;
 * - [pull] rend les entrées de tous les membres, y compris les siennes, et un curseur pour l'appel suivant ;
 * - les photos sont adressées par leur SHA-256 en hexadécimal minuscule, vérifié à l'envoi.
 */
interface SyncBackend {
    suspend fun push(envelopes: List<SyncEnvelope>)

    /** Entrées arrivées depuis [since] ; `null` pour tout reprendre depuis le début. */
    suspend fun pull(since: SyncCursor?): PullResult

    /** @throws IllegalArgumentException si [sha256] ne correspond pas à [bytes]. */
    suspend fun putPhoto(sha256: String, bytes: ByteArray)

    /** La photo, ou `null` si elle n'est pas (encore) arrivée. */
    suspend fun getPhoto(sha256: String): ByteArray?

    /** Les empreintes des photos que le transport contient. */
    suspend fun photos(): Set<String>

    /** Efface la photo ; sans effet si elle n'y est pas. À l'appelant de savoir que plus rien ne s'en sert. */
    suspend fun deletePhoto(sha256: String)
}
