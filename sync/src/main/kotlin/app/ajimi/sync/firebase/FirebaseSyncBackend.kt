package app.ajimi.sync.firebase

import app.ajimi.sync.PhotoRefusedException
import app.ajimi.sync.PullResult
import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NewerCipherFormatException
import app.ajimi.sync.crypto.NotebookCipher
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * Synchro par Firebase (AJI-71) : une base Firestore, protégée par `firebase/firestore.rules`.
 *
 * ```
 * notebooks/<carnet>/journal/<entrée>           une entrée, au contenu chiffré
 * notebooks/<carnet>/photos/<nom>               une photo : sa taille, et si elle a été effacée
 * notebooks/<carnet>/photos/<nom>/parts/<n>     son contenu chiffré, en morceaux (un document fait 1 Mio au plus)
 * ```
 *
 * **Rien de sauté** : le serveur date une entrée quand il reçoit la demande, un peu avant qu'elle ne soit visible. Deux
 * téléphones qui écrivent en même temps peuvent donc se doubler. Chaque lecture reprend [OVERLAP] avant la précédente,
 * et le curseur garde les entrées déjà rendues dans cet intervalle.
 *
 * **Peu de lectures** : le quota gratuit les compte une par une. On ne lit que ce qui a changé, photos comprises.
 *
 * @param photoMemory ce que ce téléphone sait des photos présentes. Perdu, il est relu en entier.
 * @param snapshotMemory les envois d'instantanés commencés : perdu, leurs morceaux peuvent rester en ligne.
 * @param knownPhotos les empreintes que le carnet connaît : le nom d'une photo sur le serveur ne les donne pas.
 */
class FirebaseSyncBackend internal constructor(
    private val config: FirebaseConfig,
    private val notebookId: String,
    private val cipher: NotebookCipher,
    private val account: TokenSource,
    private val photoMemory: TextStore,
    snapshotMemory: SnapshotMemory,
    private val knownPhotos: suspend () -> Collection<String>,
    private val firestore: Firestore,
) : SyncBackend {

    constructor(
        config: FirebaseConfig,
        notebookId: String,
        cipher: NotebookCipher,
        account: TokenSource,
        photoMemory: TextStore,
        snapshotMemory: SnapshotMemory,
        knownPhotos: suspend () -> Collection<String>,
        http: FirebaseHttp = UrlConnectionFirebaseHttp,
    ) : this(config, notebookId, cipher, account, photoMemory, snapshotMemory, knownPhotos, Firestore(config, account, http))

    init {
        require(NOTEBOOK.matches(notebookId)) { "Identifiant de carnet invalide" }
    }

    private val root = "notebooks/$notebookId"
    private val snapshots = Snapshots(root, notebookId, cipher, account, firestore, snapshotMemory)

    // --- Journal ---

    /** L'instantané dont une page a été rendue, prêt pour la suivante. */
    private var reading: SnapshotReader? = null

    private class Sealed(val envelope: SyncEnvelope, val body: ByteArray)

    override suspend fun push(envelopes: List<SyncEnvelope>): Set<String> {
        val uid = account.uid()
        val held = mutableSetOf<String>()
        val batch = mutableListOf<Sealed>()
        var bytes = 0
        suspend fun flush() {
            held += send(batch.toList(), uid)
            batch.clear()
            bytes = 0
        }
        for (envelope in envelopes.distinctBy { it.id }) {
            val body = cipher.sealEntry(envelope)
            if (body.size > MAX_ENTRY_BYTES) {
                held += envelope.id
                continue
            }
            if (batch.size == MAX_BATCH || bytes + body.size > MAX_BATCH_BYTES) flush()
            batch += Sealed(envelope, body)
            bytes += body.size
        }
        flush()
        return held
    }

    /**
     * Envoie [entries] d'un bloc. Une entrée déjà arrivée ou inacceptable fait refuser tout le bloc : on écarte alors
     * celles-là, et on renvoie les autres. @return les entrées que le serveur n'accepte pas.
     */
    private suspend fun send(entries: List<Sealed>, uid: String): Set<String> {
        if (entries.isEmpty()) return emptySet()
        val refused = firestore.commit(entries.map { write(it, uid) }) ?: return emptySet()
        // Échoue si c'est le téléphone entier qui n'a plus accès : aucune entrée n'est alors en cause.
        val present = firestore.get(entries.map { path(it) }, fields = listOf("hlc")).map { it.id }.toSet()
        val (ahead, rest) = entries.filter { it.envelope.id !in present }.partition { isAhead(it.envelope.hlc, refused.serverNow) }
        val held = ahead.map { it.envelope.id }.toSet()
        return held + when {
            rest.size < entries.size -> send(rest, uid)
            rest.size == 1 -> setOf(rest.single().envelope.id)
            else -> send(rest.take(rest.size / 2), uid) + send(rest.drop(rest.size / 2), uid)
        }
    }

    private fun path(entry: Sealed) = "$root/journal/${entry.envelope.id}"

    private fun write(entry: Sealed, uid: String) = SetDocument(
        path = path(entry),
        fields = mapOf(
            "authorId" to entry.envelope.authorId,
            "deviceId" to uid,
            "hlc" to entry.envelope.hlc,
            "schemaVersion" to entry.envelope.schemaVersion,
            "body" to entry.body,
        ),
        serverTime = "receivedAt",
    )

    /** Datée de plus d'un jour dans le futur : le serveur la refusera tant que ce jour n'est pas venu. */
    private fun isAhead(hlc: String, serverNow: Long?): Boolean {
        val wall = hlc.substringBefore('-').toLongOrNull() ?: return false
        return serverNow != null && wall > serverNow + MAX_AHEAD.toMillis()
    }

    override suspend fun pull(since: SyncCursor?): PullResult = pull(since, Int.MAX_VALUE)

    /**
     * Une lecture coupée à [max] garde, dans la position, l'heure de lecture du début de la série et le dernier
     * document lu : la suite reprend juste après lui, sans relire ni recompter les lectures déjà faites (AJI-48).
     */
    override suspend fun pull(since: SyncCursor?, max: Int): PullResult {
        val previous = since?.let { Position.parse(it.value) }
        val resume = previous?.resume
        // Ce qui est avant l'instantané a pu être effacé en ligne (AJI-110), même au milieu d'une lecture coupée (AJI-116).
        fromSnapshot(previous, max)?.let { return it }
        val recent = mutableListOf<Pair<String, Instant>>()
        val received = mutableListOf<SyncEnvelope>()
        var rejected = 0
        val later = mutableSetOf<String>()
        var newer = 0
        fun take(document: Document) {
            try {
                val envelope = open(document)
                if (envelope == null) rejected++ else received += envelope
            } catch (_: NewerCipherFormatException) {
                // Une seule entrée ne doit pas arrêter la réception des autres : elle sera relue après une mise à jour.
                newer++
                if (later.size < MAX_LATER) later += document.id
            }
        }
        // Mises de côté par une version qui ne savait pas les lire : celle-ci le sait peut-être.
        if (previous != null && previous.later.isNotEmpty()) {
            if (previous.laterFormat < NotebookCipher.FORMAT_VERSION) {
                previous.later.chunked(PAGE).forEach { ids -> firestore.get(ids.map { "$root/journal/$it" }, ENTRY_FIELDS).forEach(::take) }
            } else {
                later += previous.later
                newer += previous.later.size
            }
        }
        val after = if (resume == null) previous?.let { it.readAt - OVERLAP } else null
        val read = firestore.changes(root, "journal", "receivedAt", after, PAGE, max, resume) { document ->
            document.time("receivedAt")?.let { recent += document.id to it }
            if ((previous == null || document.id !in previous.seen) && document.id !in later) take(document)
        }
        // En cours de série, tout ce qui était écrit à son début sera rendu : c'est cette heure qui compte.
        val series = previous?.takeIf { resume != null }
        val readAt = series?.readAt ?: read.readAt
        val carried = series?.seen.orEmpty()
        val seen = carried + recent.filter { (_, at) -> at > readAt - OVERLAP }.map { it.first }
        val position = Position(readAt, seen, later, NotebookCipher.FORMAT_VERSION, read.last.takeIf { read.more }, previous?.seenMark)
        return PullResult(
            received.distinctBy { it.id }.sortedBy { it.hlc },
            SyncCursor(position.encode()),
            rejected,
            newer,
            more = read.more,
        )
    }

    /**
     * L'instantané en cours, si ce téléphone n'a pas encore lu tout ce qu'il couvre : nouveau téléphone, ou revenu d'une
     * sauvegarde ancienne. La lecture reprend ensuite après lui. `null` s'il n'y en a pas.
     * @throws NewerCipherFormatException s'il vient d'une version plus récente de l'app. Lire le journal à la place
     * donnerait un carnet incomplet : ce que l'instantané couvre a pu y être effacé (AJI-114).
     */
    private suspend fun fromSnapshot(previous: Position?, max: Int): PullResult? {
        val current = snapshots.current() ?: return null
        // Une série coupée n'a lu que jusqu'à son dernier document, quelle que soit l'heure de son début.
        val readUntil = previous?.let { it.resume?.time ?: (it.readAt - OVERLAP) }
        if (readUntil != null && readUntil >= current.coversUntil) return null
        val done = previous?.snapshot?.takeIf { it.id == current.id }?.count ?: 0
        // D'une page à l'autre, la lecture reste ouverte ; coupée, ou l'instantané remplacé, on le rouvre.
        val reader = reading?.takeIf { it.id == current.id && it.count == done } ?: snapshots.open(current).also { it.skip(done) }
        reading = null
        val envelopes = reader.take(max)
        if (envelopes.size == max) {
            reading = reader
            // Le reste de la position ne bouge pas tant que l'instantané n'est pas lu en entier.
            val position = (previous ?: Position(Instant.EPOCH, emptySet())).at(SnapshotPlace(current.id, reader.count))
            return PullResult(envelopes.sortedBy { it.hlc }, SyncCursor(position.encode()), more = true)
        }
        // La suite reprend juste après ce qu'il couvre.
        val position = Position(current.coversUntil + OVERLAP, emptySet(), seenMark = previous?.seenMark)
        return PullResult(envelopes.sortedBy { it.hlc }, SyncCursor(position.encode()), more = true)
    }

    /**
     * Dit au carnet jusqu'où ce téléphone a tout lu : le propriétaire peut alors compacter jusque-là. Dit avant que la
     * position soit enregistrée, un téléphone coupé entre les deux attendrait des entrées effacées (AJI-116). Pas plus
     * d'une fois toutes les [SEEN_STEP], pour ne pas user le quota d'écritures. Refusé (règles d'une version
     * précédente), on n'insiste pas avant la prochaine fois.
     */
    override suspend fun saved(cursor: SyncCursor): SyncCursor {
        val position = Position.parse(cursor.value) ?: return cursor
        // Une entrée mise de côté n'est pas lue : elle doit rester en ligne jusqu'à la mise à jour de ce téléphone (AJI-113).
        if (position.resume != null || position.later.isNotEmpty()) return cursor
        val until = position.readAt - OVERLAP
        if (position.seenMark != null && until < position.seenMark + SEEN_STEP) return cursor
        try {
            firestore.commit(listOf(UpdateDocument("$root/devices/${account.uid()}", mapOf("seenUntil" to until))))
        } catch (_: IOException) {
            // Tout est déjà reçu et enregistré : la synchro n'a pas échoué pour autant.
            return cursor
        }
        return SyncCursor(Position(position.readAt, position.seen, seenMark = until).encode())
    }

    // --- Compaction (AJI-110), par le propriétaire ---

    /** Efface les restes d'instantanés remplacés ou jamais publiés (AJI-117). À faire avant d'en publier un autre. */
    suspend fun tidySnapshots() = snapshots.tidy()

    /** Jusqu'où un nouvel instantané peut aller, ou `null` s'il est trop tôt (voir [Snapshots.nextPoint]). */
    suspend fun compactionPoint(): Instant? = snapshots.nextPoint()

    /**
     * Publie l'instantané de [entries], couvrant jusqu'à [until]. @return faux si c'est refusé.
     * @param refused des entrées que ce téléphone n'a pas acceptées : reprises telles quelles, du journal en ligne ou de
     *   l'instantané précédent, car un autre téléphone sait peut-être les lire (AJI-113).
     * @param isRead voir [Snapshots.publish] ; remplacé dans les tests seulement.
     */
    suspend fun publishSnapshot(
        entries: List<SyncEnvelope>,
        until: Instant,
        refused: Set<String> = emptySet(),
        isRead: suspend (Instant) -> Boolean = snapshots::isReadByAll,
    ): Boolean {
        val missing = refused - entries.map { it.id }.toSet()
        if (missing.isEmpty()) return snapshots.publish(entries, until, isRead)
        val carried = snapshots.current()?.let { current ->
            snapshots.open(current).let { reader -> generateSequence { reader.next() }.filter { it.id in missing }.toList() }
        }.orEmpty()
        val online = (missing - carried.map { it.id }.toSet()).chunked(PAGE).flatMap { ids ->
            firestore.get(ids.map { "$root/journal/$it" }, ENTRY_FIELDS).mapNotNull(::open)
        }
        return snapshots.publish(entries + carried + online, until, isRead)
    }

    /** Efface en ligne jusqu'à [max] entrées couvertes par l'instantané. @return combien. */
    suspend fun purgeCovered(max: Int): Int = snapshots.purge(max)

    /**
     * La clé ouvre au moins une des premières entrées en ligne, et c'est une entrée que [isKnown] connaît déjà, à
     * l'identique. Sans cela, un carnet en ligne peut avoir été monté de toutes pièces avec une clé choisie par un autre.
     */
    suspend fun proves(isKnown: suspend (SyncEnvelope) -> Boolean): Boolean {
        val first = firestore.first(root, "journal", "receivedAt", count = PROOF_ENTRIES)
        if (first.any { document -> open(document)?.let { isKnown(it) } == true }) return true
        // Les premières entrées ont pu être effacées, couvertes par l'instantané (AJI-110) : il les remplace ici.
        val current = snapshots.current() ?: return false
        return ifReadable {
            val reader = snapshots.open(current)
            var entry = reader.next()
            while (entry != null && !isKnown(entry)) entry = reader.next()
            entry != null
        } ?: false
    }

    /** Vrai si la clé ouvre le journal en ligne, ou s'il est vide. Plusieurs essais : une entrée peut être abîmée. */
    suspend fun opensJournal(): Boolean {
        val current = snapshots.current()
        if (current != null) return ifReadable { snapshots.open(current) } != null
        val entries = firestore.first(root, "journal", "receivedAt", count = 5)
        return entries.isEmpty() || entries.any { open(it) != null }
    }

    /** `null` si l'instantané ne s'ouvre pas ; trop récent ou trop gros, ce n'est pas la clé qui est en cause. */
    private inline fun <T> ifReadable(read: () -> T): T? = try {
        read()
    } catch (e: NewerCipherFormatException) {
        throw e
    } catch (e: SnapshotTooLargeException) {
        throw e
    } catch (_: IOException) {
        null
    }

    private fun open(document: Document): SyncEnvelope? {
        val header = SyncEnvelope(
            id = document.id,
            notebookId = notebookId,
            authorId = document.text("authorId") ?: return null,
            hlc = document.text("hlc") ?: return null,
            schemaVersion = document.int("schemaVersion") ?: return null,
            body = "",
        )
        return cipher.openEntry(header, document.bytes("body") ?: return null)
    }

    /** Un instantané lu en partie : [count] entrées déjà rendues. */
    internal class SnapshotPlace(val id: String, val count: Int)

    /**
     * Jusqu'où le journal a été lu, et les entrées rendues dans l'intervalle qui sera relu. [later] : les entrées
     * d'une version plus récente, mises de côté par une app qui lisait jusqu'à la version [laterFormat].
     */
    internal class Position(
        val readAt: Instant,
        val seen: Set<String>,
        val later: Set<String> = emptySet(),
        val laterFormat: Int = 0,
        /** Le dernier document d'une lecture coupée : la suite reprend après lui. */
        val resume: Firestore.Resume? = null,
        /** Ce que ce téléphone a dit au carnet avoir tout lu (AJI-110). */
        val seenMark: Instant? = null,
        /** L'instantané en cours de lecture : le reste de la position est alors celui d'avant (AJI-119). */
        val snapshot: SnapshotPlace? = null,
    ) {
        fun at(place: SnapshotPlace) = Position(readAt, seen, later, laterFormat, resume, seenMark, place)

        fun encode(): String = (
            listOf(readAt.toString()) + seen + later.map { "$LATER$laterFormat $it" } +
                listOfNotNull(
                    resume?.let {
                        "$RESUME${it.time} ${it.path}"
                    },
                    seenMark?.let { "$SEEN$it" },
                    snapshot?.let { "$SNAPSHOT${it.count} ${it.id}" },
                )
            ).joinToString("\n")

        companion object {
            private const val LATER = "!"
            private const val RESUME = ">"
            private const val SEEN = "~"
            private const val SNAPSHOT = "@"

            /** `null` pour le curseur d'un autre transport : on relit tout, les doublons sont ignorés plus loin. */
            fun parse(text: String): Position? {
                val lines = text.split('\n')
                val readAt = runCatching { Instant.parse(lines.first()) }.getOrNull() ?: return null
                val (places, known) = lines.drop(1).partition { it.startsWith(SNAPSHOT) }
                val snapshot = places.firstOrNull()?.removePrefix(SNAPSHOT)?.split(' ', limit = 2)?.takeIf { it.size == 2 }
                    ?.let { (count, id) -> count.toIntOrNull()?.takeIf { it > 0 }?.let { SnapshotPlace(id, it) } }
                val (marks, others) = known.partition { it.startsWith(SEEN) }
                val seenMark = marks.firstOrNull()?.let { runCatching { Instant.parse(it.removePrefix(SEEN)) }.getOrNull() }
                val (resumes, rest) = others.partition { it.startsWith(RESUME) }
                val (marked, seen) = rest.partition { it.startsWith(LATER) }
                val later = marked.mapNotNull { line ->
                    val (format, id) = line.removePrefix(LATER).split(' ', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
                    format.toIntOrNull()?.let { it to id }
                }
                val resume = resumes.firstOrNull()?.removePrefix(RESUME)?.split(' ', limit = 2)?.takeIf {
                    it.size == 2
                }?.let { (time, path) ->
                    runCatching { Firestore.Resume(Instant.parse(time), path) }.getOrNull()
                }
                return Position(
                    readAt,
                    seen.toSet(),
                    later.map {
                        it.second
                    }.toSet(),
                    later.minOfOrNull { it.first } ?: 0,
                    resume,
                    seenMark,
                    snapshot,
                )
            }
        }
    }

    // --- Photos ---

    /** @param sizes les photos présentes, par leur nom sur le serveur, et la taille de leur contenu chiffré. */
    @Serializable
    private data class PhotoIndex(
        val projectId: String,
        val notebookId: String,
        val readAt: String? = null,
        val sizes: Map<String, Int> = emptyMap(),
    )

    private suspend fun photoIndex(): PhotoIndex = photoMemory.load()
        ?.let { text -> runCatching { Json.decodeFromString(PhotoIndex.serializer(), text) }.getOrNull() }
        ?.takeIf { it.projectId == config.projectId && it.notebookId == notebookId }
        ?: PhotoIndex(config.projectId, notebookId)

    private suspend fun save(index: PhotoIndex) = photoMemory.save(Json.encodeToString(PhotoIndex.serializer(), index))

    private suspend fun refreshPhotos(): PhotoIndex {
        val index = photoIndex()
        val sizes = index.sizes.toMutableMap()
        val after = index.readAt?.let { Instant.parse(it) - OVERLAP }
        val readAt = firestore.changes(root, "photos", "changedAt", after, PAGE) { document ->
            val size = document.int("size")
            if (document.flag("removed") == false && size != null && size in 1..MAX_PHOTO_BYTES) {
                sizes[document.id] = size
            } else {
                sizes -= document.id
            }
        }
        return index.copy(readAt = readAt.toString(), sizes = sizes).also { save(it) }
    }

    override suspend fun photos(): Set<String> {
        val present = refreshPhotos().sizes.keys
        return knownPhotos().filter { Sha256.isValid(it) && cipher.photoName(it) in present }.toSet()
    }

    /** La place prise par les photos du carnet, d'après la dernière lecture. */
    suspend fun photoBytes(): Long = photoIndex().sizes.values.sumOf { it.toLong() }

    /** Les photos et l'instantané du journal : l'essentiel de la place prise. Le gratuit s'arrête à 1 Gio en tout. */
    suspend fun onlineBytes(): Long = photoBytes() + try {
        snapshots.bytes()
    } catch (_: IOException) {
        // Une indication seulement : elle ne fait pas échouer une synchro finie.
        0
    }

    override suspend fun putPhoto(sha256: String, bytes: ByteArray) {
        val sealed = cipher.sealPhoto(sha256, bytes)
        if (sealed.size > MAX_PHOTO_BYTES) throw PhotoRefusedException()
        val name = cipher.photoName(sha256)
        // D'un bloc : une photo annoncée est toujours entière, et deux téléphones ne mélangent pas leurs morceaux.
        val parts = (0 until partCount(sealed.size)).map { n ->
            val part = sealed.copyOfRange(n * PART_BYTES, minOf(sealed.size, (n + 1) * PART_BYTES))
            SetDocument(partPath(name, n), mapOf("data" to part))
        }
        if (firestore.commit(listOf(photoDocument(name, sealed.size, removed = false)) + parts) != null && !isPresent(name)) {
            throw FirebaseUnavailableException("photo refusée")
        }
        photoIndex().let { save(it.copy(sizes = it.sizes + (name to sealed.size))) }
    }

    override suspend fun getPhoto(sha256: String): ByteArray? {
        if (!Sha256.isValid(sha256)) return null
        val name = cipher.photoName(sha256)
        val size = photoIndex().sizes[name] ?: refreshPhotos().sizes[name] ?: return null
        val paths = (0 until partCount(size)).map { partPath(name, it) }
        val parts = firestore.get(paths, fields = listOf("data")).associate { it.path to it.bytes("data") }
        val sealed = paths.map { parts[it] ?: return null }.fold(ByteArray(0)) { all, part -> all + part }
        return cipher.openPhoto(sha256, sealed)
    }

    override suspend fun deletePhoto(sha256: String) {
        val name = cipher.photoName(sha256)
        val size = photoIndex().sizes[name] ?: refreshPhotos().sizes[name] ?: return
        val parts = (0 until partCount(size)).map { DeleteDocument(partPath(name, it)) }
        if (firestore.commit(listOf(photoDocument(name, size, removed = true)) + parts) != null && isPresent(name)) {
            throw FirebaseUnavailableException("effacement refusé")
        }
        photoIndex().let { save(it.copy(sizes = it.sizes - name)) }
    }

    private suspend fun photoDocument(name: String, size: Int, removed: Boolean) = SetDocument(
        path = "$root/photos/$name",
        fields = mapOf("deviceId" to account.uid(), "size" to size, "removed" to removed),
        serverTime = "changedAt",
    )

    /** Un autre téléphone a pu faire la même chose juste avant, ou notre demande passer malgré une coupure. */
    private suspend fun isPresent(name: String): Boolean =
        firestore.get(listOf("$root/photos/$name"), fields = listOf("removed")).any { it.flag("removed") == false }

    private fun partPath(name: String, n: Int) = "$root/photos/$name/parts/$n"

    companion object {
        /** Bien plus qu'une écriture ne peut durer (Firestore les arrête avant cinq minutes). */
        val OVERLAP: Duration = Duration.ofMinutes(10)

        /** Les premières entrées, dans l'ordre d'arrivée : celles du fondateur, donc l'histoire commune. */
        const val PROOF_ENTRIES = 20

        /** La place gratuite, pour toute la base. */
        const val FREE_BYTES = 1L shl 30

        // Les quatre limites suivantes sont aussi dans firebase/firestore.rules : les changer ensemble.
        const val MAX_ENTRY_BYTES = 197_632
        const val PART_BYTES = 1_000_000
        const val MAX_PHOTO_BYTES = 5 * PART_BYTES
        private val MAX_AHEAD = Duration.ofHours(24)

        /** Un téléphone dit où il en est au plus toutes les six heures. */
        val SEEN_STEP: Duration = Duration.ofHours(6)

        private const val MAX_BATCH = 200

        /** Au-delà, une entrée d'une version plus récente est comptée mais pas gardée : le curseur reste petit. */
        internal const val MAX_LATER = 500
        private val ENTRY_FIELDS = listOf("authorId", "hlc", "schemaVersion", "body")
        private const val MAX_BATCH_BYTES = 3 * 1024 * 1024
        internal const val PAGE = 100
        internal fun partCount(size: Int) = (size + PART_BYTES - 1) / PART_BYTES

        private val NOTEBOOK = Regex("^[0-9a-f-]{36}$")
    }
}
