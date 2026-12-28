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

/**
 * @param rejected combien d'entrées reçues étaient abîmées ou falsifiées, et ont été écartées par le transport.
 * @param newer combien d'entrées viennent d'une version plus récente d'Ajimi : mises de côté, elles seront relues
 *   après une mise à jour de l'app, sans retenir les autres (AJI-84).
 * @param more vrai si d'autres entrées attendent après [cursor] : la page a été coupée (AJI-48).
 */
data class PullResult(
    val envelopes: List<SyncEnvelope>,
    val cursor: SyncCursor,
    val rejected: Int = 0,
    val newer: Int = 0,
    val more: Boolean = false,
)

/** Le transport ne prendra jamais cette photo (trop grosse) : inutile de réessayer, les autres peuvent partir. */
class PhotoRefusedException : Exception("Photo refusée par le transport")

/**
 * Transport de la synchro. Ni la base locale ni l'UI ne savent s'il s'agit d'un dossier ou d'un serveur.
 *
 * Règles communes à toutes les implémentations :
 * - [push] est idempotent : renvoyer une entrée déjà envoyée (même [SyncEnvelope.id]) ne la duplique pas ;
 * - [pull] rend les entrées de tous les membres, y compris les siennes, et un curseur pour l'appel suivant ;
 * - les photos sont adressées par leur SHA-256 en hexadécimal minuscule, vérifié à l'envoi.
 */
interface SyncBackend {
    /**
     * @return les [SyncEnvelope.id] que le transport n'accepte pas, au moins pour l'instant (datées trop loin dans le
     *   futur par un téléphone mal réglé, trop grosses). À garder et à renvoyer ; elles n'ont pas bloqué les autres.
     */
    suspend fun push(envelopes: List<SyncEnvelope>): Set<String>

    /** Entrées arrivées depuis [since] ; `null` pour tout reprendre depuis le début. */
    suspend fun pull(since: SyncCursor?): PullResult

    /**
     * Comme [pull], mais s'arrête vers [max] entrées et dit s'il en reste ([PullResult.more]) : le journal reçu n'est
     * pas tout gardé en mémoire, et la position est sauvée page par page (AJI-48). Une page peut dépasser un peu [max]
     * (un lot du dossier ne se coupe pas). Par défaut, tout d'un coup.
     */
    suspend fun pull(since: SyncCursor?, max: Int): PullResult = pull(since)

    /**
     * Tout ce qui précède [cursor] est appliqué, et cette position est enregistrée sur ce téléphone : le transport peut
     * le dire aux autres, qui n'ont plus à garder ces entrées pour lui (AJI-116). À n'appeler qu'à la fin d'une lecture
     * ([PullResult.more] faux). Un échec du réseau est sans suite : ce sera redit après une prochaine lecture.
     * @return la position à enregistrer à la place de [cursor].
     */
    suspend fun saved(cursor: SyncCursor): SyncCursor = cursor

    /**
     * @throws IllegalArgumentException si [sha256] ne correspond pas à [bytes].
     * @throws PhotoRefusedException si elle est trop grosse pour ce transport.
     */
    suspend fun putPhoto(sha256: String, bytes: ByteArray)

    /** La photo, ou `null` si elle n'est pas (encore) arrivée. */
    suspend fun getPhoto(sha256: String): ByteArray?

    /** Les empreintes des photos que le transport contient. */
    suspend fun photos(): Set<String>

    /** Efface la photo ; sans effet si elle n'y est pas. À l'appelant de savoir que plus rien ne s'en sert. */
    suspend fun deletePhoto(sha256: String)
}
