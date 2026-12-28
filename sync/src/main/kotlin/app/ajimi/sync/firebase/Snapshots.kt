package app.ajimi.sync.firebase

import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NotebookCipher
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * L'instantané du journal (AJI-110) : les entrées qui comptent encore, pour qu'un nouveau téléphone n'ait pas à relire
 * tout l'historique. Fait par le propriétaire, chiffré avec la clé du carnet.
 *
 * ```
 * notebooks/<carnet>                          snapshot : l'instantané en cours ; compactedUntil : ce qu'il couvre
 * notebooks/<carnet>/snapshots/<id>           deviceId, parts, coversUntil, madeAt
 * notebooks/<carnet>/snapshots/<id>/parts/<n> data : le contenu chiffré, en morceaux d'1 Mo au plus
 * ```
 *
 * Il couvre les entrées arrivées avant `compactedUntil` : jusque-là, tous les téléphones du carnet ont tout lu
 * (`seenUntil` de chacun). Ces entrées peuvent alors être effacées en ligne : aucun téléphone ne les attend plus, et un
 * nouveau les trouve dans l'instantané. Une entrée remplacée depuis (tous ses champs réécrits plus tard) n'y est pas :
 * rejouer l'instantané redonne le même carnet.
 */
internal class Snapshots(
    private val root: String,
    private val notebookId: String,
    private val cipher: NotebookCipher,
    private val account: TokenSource,
    private val firestore: Firestore,
    private val memory: SnapshotMemory,
) {
    /** L'instantané en cours, s'il y en a un. */
    class Current(val id: String, val coversUntil: Instant)

    suspend fun current(): Current? {
        val notebook = firestore.get(listOf(root), fields = listOf("snapshot", "compactedUntil")).firstOrNull()
        val id = notebook?.text("snapshot")
        val until = notebook?.time("compactedUntil")
        return (if (id != null && until != null) Current(id, until) else null).also { lastCurrent = it }
    }

    /** Le dernier vu par [current] : la synchro le demande à chaque passe, inutile de le relire. */
    private var lastCurrent: Current? = null

    /**
     * La place prise par l'instantané en cours, arrondie au morceau (1 Mo) : sa taille exacte n'est pas notée en ligne.
     * Une lecture à chaque nouvel instantané, pas plus.
     */
    suspend fun bytes(): Long {
        val id = lastCurrent?.id ?: return 0
        val parts = memory.parts(id) ?: (parts(id) ?: return 0).also { memory.remember(id, it) }
        return parts.toLong() * FirebaseSyncBackend.PART_BYTES
    }

    private suspend fun parts(id: String): Int? =
        firestore.get(listOf("$root/snapshots/$id"), fields = listOf("parts")).firstOrNull()?.int("parts")?.takeIf { it in 1..MAX_PARTS }

    /**
     * Ouvre l'instantané [current], à lire entrée par entrée (AJI-119).
     * @throws java.io.IOException s'il manque un morceau ou s'il ne s'ouvre pas : remplacé entre-temps, on réessaiera.
     * @throws app.ajimi.sync.crypto.NewerCipherFormatException s'il vient d'une version plus récente de l'app.
     */
    suspend fun open(current: Current): SnapshotReader {
        val count = parts(current.id) ?: throw FirebaseUnavailableException("instantané introuvable")
        val paths = (0 until count).map { "$root/snapshots/${current.id}/parts/$it" }
        val sealed = ByteArrayOutputStream()
        // Quelques morceaux par demande : vingt d'un coup feraient une réponse de 27 Mo, tenue en entier.
        for (some in paths.chunked(PARTS_AT_ONCE)) {
            val parts = firestore.get(some, fields = listOf("data")).associate { it.path to it.bytes("data") }
            some.forEach { sealed.write(parts[it] ?: throw FirebaseUnavailableException("instantané incomplet")) }
        }
        val plain = cipher.openSnapshot(current.id, sealed.toByteArray()) ?: throw FirebaseUnavailableException("instantané illisible")
        return SnapshotReader(current.id, notebookId, plain)
    }

    /**
     * Le point jusqu'où un nouvel instantané peut aller : ce que tous les téléphones du carnet ont lu. `null` si un
     * téléphone ne l'a jamais dit (ancienne version de l'app), ou si l'instantané en cours va déjà presque aussi loin.
     */
    suspend fun nextPoint(): Instant? {
        // Les règles refusent moins d'une heure : un bogue ici ne peut pas effacer ce qui vient d'arriver (AJI-121).
        val until = minOf(readByAll() ?: return null, Instant.now() - MARGIN)
        val covered = current()?.coversUntil
        return until.takeIf { covered == null || it > covered + MIN_STEP }
    }

    /** Tous les téléphones du carnet ont lu ce qui est arrivé avant [until]. */
    suspend fun isReadByAll(until: Instant): Boolean = readByAll().let { it != null && until <= it }

    /** Le plus petit `seenUntil`, ou `null` si un téléphone ne l'a jamais dit. */
    private suspend fun readByAll(): Instant? {
        val removed = firestore.some(root, "removed", emptyList(), MAX_LISTED).map { it.id }.toSet()
        var point: Instant? = null
        var everyone = true
        firestore.changes(root, "devices", "joinedAt", after = null, pageSize = FirebaseSyncBackend.PAGE) { device ->
            if (device.time("revokedAt") != null || device.text("memberId") in removed) return@changes
            val seen = device.time("seenUntil")
            if (seen == null) everyone = false else point = point?.let { minOf(it, seen) } ?: seen
        }
        return point?.takeIf { everyone }
    }

    /**
     * Publie un instantané de [entries] qui couvre jusqu'à [until], et efface le précédent.
     * @param isRead vérifié une fois tout envoyé, juste avant de publier : un téléphone a pu entrer dans le carnet entre-temps,
     *   et compter sur des entrées que la suite effacera (AJI-121).
     * @return faux si c'est refusé (ce téléphone n'est pas celui du propriétaire, règles pas encore publiées, trop gros…).
     */
    suspend fun publish(entries: List<SyncEnvelope>, until: Instant, isRead: suspend (Instant) -> Boolean): Boolean {
        val plain = SnapshotContent.encode(entries) ?: return false
        val previous = current()
        val id = newId()
        val sealed = cipher.sealSnapshot(id, plain)
        val count = FirebaseSyncBackend.partCount(sealed.size)
        if (count > MAX_PARTS) return false
        val paths = (0 until count).map { "$root/snapshots/$id/parts/$it" }
        // Avant le premier morceau : coupé ensuite, on saura quoi effacer (AJI-117).
        memory.start(id)
        // Un morceau par écriture : une demande ne doit pas dépasser quelques Mo. Les morceaux d'abord, la fiche ensuite.
        for ((n, path) in paths.withIndex()) {
            val part = sealed.copyOfRange(n * FirebaseSyncBackend.PART_BYTES, minOf(sealed.size, (n + 1) * FirebaseSyncBackend.PART_BYTES))
            if (firestore.commit(listOf(SetDocument(path, mapOf("data" to part)))) != null) return false.also { forget(id, paths.take(n)) }
        }
        if (!isRead(until)) return false.also { forget(id, paths) }
        val meta = SetDocument(
            "$root/snapshots/$id",
            mapOf("deviceId" to account.uid(), "parts" to count, "coversUntil" to until),
            serverTime = "madeAt",
        )
        val pointer = UpdateDocument(root, mapOf("snapshot" to id, "compactedUntil" to until))
        if (firestore.commit(listOf(meta, pointer)) != null) return false.also { forget(id, paths) }
        memory.finish(id)
        // Un téléphone en train de lire l'ancien le relira à la synchro suivante, à sa nouvelle place.
        if (previous != null) erase(previous.id)
        return true
    }

    /** Les morceaux d'un instantané jamais publié : le propriétaire peut les reprendre. */
    private suspend fun forget(id: String, paths: List<String>) {
        if (paths.isEmpty() || firestore.commit(paths.map(::DeleteDocument)) == null) memory.finish(id)
    }

    /** @return faux si c'est refusé : c'est l'instantané en cours, ou ce téléphone n'est pas celui du propriétaire. */
    private suspend fun erase(id: String): Boolean = firestore.commit(allPaths("$root/snapshots/$id").map(::DeleteDocument)) == null

    /**
     * Efface ce que des envois coupés et des remplacements inachevés ont laissé en ligne (AJI-117) : tout instantané qui
     * n'est pas celui en cours, et les morceaux de ceux que ce téléphone n'a pas fini d'envoyer.
     */
    suspend fun tidy() {
        // La liste d'abord : un instantané publié juste après n'y est pas, et on ne l'efface donc pas.
        val listed = firestore.some(root, "snapshots", emptyList(), FirebaseSyncBackend.PAGE).map { it.id }
        val started = memory.started()
        if (listed.isEmpty() && started.isEmpty()) return
        val current = current()?.id
        for (id in started + listed) if (id == current || erase(id)) memory.finish(id)
    }

    /**
     * Efface en ligne jusqu'à [max] entrées couvertes par l'instantané, les plus anciennes d'abord.
     * @return combien sont parties ; moins que [max] quand il n'en reste plus.
     */
    suspend fun purge(max: Int): Int {
        val until = current()?.coversUntil ?: return 0
        val old = firestore.oldest(root, "journal", "receivedAt", before = until, count = max)
        old.chunked(MAX_DELETES).forEach { batch ->
            if (firestore.commit(batch.map { DeleteDocument(it.path) }) != null) throw AccessRefusedException()
        }
        return old.size
    }

    /** Un UUIDv7 : l'heure, puis du hasard. */
    private fun newId(): String {
        val random = UUID.randomUUID().toString()
        val time = "%012x".format(System.currentTimeMillis())
        return "${time.take(8)}-${time.drop(8)}-7${random.substring(15, 18)}-${random.substring(19, 23)}-${random.substring(24)}"
            .let { it.replaceRange(19, 20, "89ab"[it[19].digitToInt(16) and 3].toString()) }
    }

    companion object {
        /** La fiche [snapshot] et tous ses morceaux possibles, les morceaux d'abord. */
        fun allPaths(snapshot: String): List<String> = (0 until MAX_PARTS).map { "$snapshot/parts/$it" } + snapshot

        /** 20 Mo chiffrés et compressés : des centaines de milliers d'entrées. Aussi dans firebase/firestore.rules. */
        const val MAX_PARTS = 20

        /** Pas de nouvel instantané pour moins d'une journée de plus. */
        val MIN_STEP: Duration = Duration.ofDays(1)

        /** L'heure exigée par les règles, et cinq minutes pour une horloge de téléphone un peu en avance. */
        val MARGIN: Duration = Duration.ofMinutes(65)

        private const val MAX_DELETES = 400
        private const val MAX_LISTED = 1000
        private const val PARTS_AT_ONCE = 4
    }
}
