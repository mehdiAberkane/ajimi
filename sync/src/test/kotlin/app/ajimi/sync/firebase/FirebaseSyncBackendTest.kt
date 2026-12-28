package app.ajimi.sync.firebase

import app.ajimi.sync.PhotoRefusedException
import app.ajimi.sync.PullResult
import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NewerCipherFormatException
import app.ajimi.sync.crypto.NotebookCipher
import app.ajimi.sync.crypto.NotebookKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Deux téléphones d'un même carnet, sur l'émulateur et avec les vraies règles d'accès. */
class FirebaseSyncBackendTest {
    private val emulator = FirestoreEmulator()
    private val notebook = uuidV7()
    private val root = "notebooks/$notebook"
    private val key = NotebookKey.generate()
    private val shas = mutableSetOf<String>()
    private val a = Phone()
    private val b = Phone()

    private class Memory(var text: String? = null) : TextStore {
        override suspend fun load() = text
        override suspend fun save(value: String) {
            text = value
        }
    }

    /** Ce qui arrive à une demande : elle passe, se perd avant le serveur, ou c'est sa réponse qui se perd. */
    private enum class Network { OK, REQUEST_LOST, REPLY_LOST }

    private inner class Phone(val member: String = uuidV7()) : TokenSource {
        val uid = "compte-" + UUID.randomUUID()
        var network = Network.OK
        val requests = mutableListOf<String>()
        val memory = Memory()
        val snapshotMemory = SnapshotMemory(Memory())

        /** Combien d'écritures passent encore avant la coupure. */
        var commitsLeft = Int.MAX_VALUE
        val http = FirebaseHttp { url, type, token, body ->
            requests += url.substringAfterLast(':')
            if (url.endsWith(":commit") && commitsLeft-- <= 0) throw IOException("coupure")
            if (network == Network.REQUEST_LOST) throw IOException("coupure")
            val reply = UrlConnectionFirebaseHttp.send(url, type, token, body)
            if (network == Network.REPLY_LOST) throw IOException("coupure")
            reply
        }
        private val config = FirebaseConfig(FirestoreEmulator.PROJECT, "cle-de-test-0123456789")
        val backend = backend(key)

        init {
            val device = mapOf("memberId" to member, "invite" to null, "joinedAt" to ServerTime, "revokedAt" to null)
            assertEquals(200, emulator.console.commit(Write("$root/devices/$uid", device)))
        }

        val firestore get() = Firestore(config, this, http, "http://${emulator.host}")

        fun backend(key: NotebookKey) = FirebaseSyncBackend(
            config,
            notebook,
            NotebookCipher(key, notebook),
            this,
            memory,
            snapshotMemory,
            {
                shas
            },
            firestore,
        )

        override suspend fun uid() = uid
        override suspend fun token(rejected: String?) = emulator.unsignedToken(uid)

        fun entry(name: String = "Chez Lu", id: String = uuidV7(), at: Instant = Instant.now()) =
            SyncEnvelope(id, notebook, member, "%015d-%05d-%s".format(at.toEpochMilli(), 0, member), 1, """{"name":"$name"}""")

        fun revoke() = assertEquals(
            200,
            emulator.console.commit(Write("$root/devices/$uid", mapOf("revokedAt" to ServerTime), merge = true)),
        )
    }

    private fun uuidV7() = UUID.randomUUID().toString().replaceRange(14, 15, "7")

    private fun photo(size: Int, seed: Int = size): Pair<String, ByteArray> {
        val bytes = Random(seed).nextBytes(size)
        return Sha256.of(bytes).also { shas += it } to bytes
    }

    private fun raw(phone: Phone, entry: SyncEnvelope, body: ByteArray, receivedAt: Any = ServerTime) = emulator.console.commit(
        Write(
            "$root/journal/${entry.id}",
            mapOf(
                "authorId" to entry.authorId,
                "deviceId" to phone.uid,
                "hlc" to entry.hlc,
                "schemaVersion" to 1,
                "body" to body,
                "receivedAt" to receivedAt,
            ),
        ),
    )

    private fun seal(entry: SyncEnvelope) = NotebookCipher(key, notebook).sealEntry(entry)

    // --- Journal ---

    @Test
    fun `both phones read what each other wrote, once`() = runTest {
        val fromA = listOf(a.entry("Chez Lu"), a.entry("Takara"))
        val fromB = b.entry("Le Bouchon")
        assertEquals(emptySet(), a.backend.push(fromA))
        val first = b.backend.pull(null)
        assertEquals(fromA.toSet(), first.envelopes.toSet())

        b.backend.push(listOf(fromB))
        val next = a.backend.pull(first.cursor)
        assertEquals(listOf(fromB), next.envelopes)
        assertEquals(emptyList(), a.backend.pull(next.cursor).envelopes)
        assertEquals(3, a.backend.pull(null).envelopes.size)
        assertEquals(3, a.backend.pull(SyncCursor("member-a/000.json")).envelopes.size, "curseur d'un autre transport")
    }

    // --- Instantané (AJI-110) ---

    @Test
    fun `a snapshot from a newer version stops the sync until the update, and moves nothing`() = runTest {
        a.backend.push(listOf(a.entry("Chez Lu")))
        val known = b.backend.pull(null).cursor
        val id = uuidV7()
        // Un format à venir, dont même les entrées ont une autre forme.
        val plain = ByteArrayOutputStream()
        GZIPOutputStream(plain).use { it.write("""{"format":2,"entries":{"tout":"autrement"}}""".encodeToByteArray()) }
        val until = Instant.now().minusSeconds(1)
        val sealed = NotebookCipher(key, notebook).sealSnapshot(id, plain.toByteArray())
        assertEquals(
            200,
            emulator.console.commit(
                Write("$root/snapshots/$id/parts/0", mapOf("data" to sealed)),
                Write("$root/snapshots/$id", mapOf("deviceId" to a.uid, "parts" to 1, "coversUntil" to until, "madeAt" to ServerTime)),
                Write(root, mapOf("snapshot" to id, "compactedUntil" to until), merge = true),
            ),
        )
        val fresh = Phone()
        val writes = { fresh.requests.count { it == "commit" } }
        assertFailsWith<NewerCipherFormatException> { fresh.backend.pull(null) }
        assertFailsWith<NewerCipherFormatException> { b.backend.pull(known) }
        assertEquals(0, writes(), "rien n'est dit lu")
        // Pas « mauvaise clé » : c'est une mise à jour qu'il faut.
        assertFailsWith<NewerCipherFormatException> { fresh.backend.opensJournal() }
        assertFailsWith<NewerCipherFormatException> { fresh.backend.proves { false } }
    }

    @Test
    fun `an entry the owner refused stays in every snapshot, and one it cannot read yet stops the compaction`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        val daysAgo = Instant.now().minusSeconds(3 * 86_400)
        suspend fun online(entry: SyncEnvelope, at: Instant, body: ByteArray = seal(entry)) = assertEquals(200, raw(b, entry, body, at))
        val kept = b.entry("Compte encore")
        val refused = b.entry("Trop long pour le propriétaire")
        val replaced = b.entry("Remplacée")
        listOf(kept, refused, replaced).forEach { online(it, daysAgo) }
        a.pullAll()
        b.pullAll()
        assertTrue(a.publishes(listOf(kept), daysAgo.plusSeconds(60), setOf(refused.id, "disparue")))
        a.backend.purgeCovered(100)
        assertEquals(0, emulator.console.below(root).count { "/journal/" in it })
        assertEquals(setOf(kept, refused), Phone().pullAll().first.toSet())

        // L'instantané suivant la reprend du précédent : elle n'est plus dans le journal.
        assertTrue(a.publishes(listOf(kept), daysAgo.plusSeconds(120), setOf(refused.id)))
        assertEquals(setOf(kept, refused), Phone().pullAll().first.toSet())
    }

    @Test
    fun `a phone does not claim to have read an entry it set aside`() = runTest {
        val newer = b.entry()
        assertEquals(200, raw(b, newer, seal(newer).also { it[0] = 2 }))
        val pulled = a.backend.pull(null)
        assertEquals(1, pulled.newer)
        assertEquals(pulled.cursor, a.backend.saved(pulled.cursor))
        val again = a.backend.pull(pulled.cursor)
        assertEquals(1, again.newer)
        a.backend.saved(again.cursor)
        b.pullAll()
        assertNull(a.backend.compactionPoint(), "rien ne sera effacé avant la mise à jour")
        assertFalse("commit" in a.requests)
    }

    /** Deux morceaux et demi, que la compression ne réduit pas. */
    private fun heavy(phone: Phone) = phone.entry(Base64.getEncoder().encodeToString(Random(1).nextBytes(2_500_000)))

    private fun snapshotDocuments() = emulator.console.below(root).filter { "/snapshots/" in it }

    /** AJI-117 */
    @Test
    fun `a snapshot cut while being sent leaves nothing once the next one is made`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        val until = Instant.now().minusSeconds(7200)
        val entry = heavy(a)
        // Coupé après chaque morceau tour à tour, puis juste avant la fiche.
        for (sent in 1..3) {
            a.commitsLeft = sent
            assertFailsWith<IOException> { a.publishes(listOf(entry), until) }
            a.commitsLeft = Int.MAX_VALUE
            assertEquals(sent, snapshotDocuments().size, "des morceaux sans fiche")
            assertEquals(1, a.snapshotMemory.started().size)
            // Un nouveau transport, comme à la synchro suivante.
            a.backend(key).tidySnapshots()
            assertEquals(emptyList(), snapshotDocuments())
            assertEquals(emptySet(), a.snapshotMemory.started())
        }
        assertTrue(a.publishes(listOf(entry), until))
        assertEquals(4, snapshotDocuments().size)
        a.backend.tidySnapshots()
        assertEquals(4, snapshotDocuments().size, "celui en cours reste")
        assertEquals(listOf(entry), Phone().pullAll().first)
    }

    @Test
    fun `a snapshot whose reply was lost is kept, and the one it replaced is erased later`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        val until = Instant.now().minusSeconds(7200)
        assertTrue(a.publishes(listOf(a.entry("Ancien")), until))
        val old = snapshotDocuments().toSet()
        // Publié, mais la coupure arrive avant l'effacement de l'ancien.
        a.commitsLeft = 2
        val entry = a.entry("Nouveau")
        assertFailsWith<IOException> { a.publishes(listOf(entry), until.plusSeconds(60)) }
        a.commitsLeft = Int.MAX_VALUE
        assertEquals(4, snapshotDocuments().size)
        // Un simple membre n'efface rien.
        b.backend.tidySnapshots()
        assertEquals(4, snapshotDocuments().size)
        a.backend.tidySnapshots()
        assertEquals(2, snapshotDocuments().size)
        assertTrue(snapshotDocuments().none { it in old })
        assertEquals(listOf(entry), Phone().pullAll().first)

        // La fiche est passée, seule sa réponse s'est perdue : c'est l'instantané en cours, on n'y touche pas.
        val id = snapshotDocuments().first().substringAfter("/snapshots/").substringBefore('/')
        a.snapshotMemory.start(id)
        a.backend.tidySnapshots()
        assertEquals(2, snapshotDocuments().size)
        assertEquals(emptySet(), a.snapshotMemory.started())
    }

    /** AJI-119 */
    @Test
    fun `a snapshot comes page by page, resumes after a restart, and starts over once replaced`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        val until = Instant.now().minusSeconds(7200)
        val entries = List(25) { a.entry("Resto $it", at = until.minusSeconds(100L - it)) }
        assertTrue(a.publishes(entries, until))
        val recent = a.entry("Après")
        a.backend.push(listOf(recent))

        val first = b.backend.pull(null, max = 10)
        assertEquals(entries.take(10), first.envelopes)
        assertTrue(first.more)
        b.requests.clear()
        val second = b.backend.pull(first.cursor, max = 10)
        assertEquals(entries.subList(10, 20), second.envelopes)
        assertEquals(1, b.requests.size, "${b.requests} : seulement si l'instantané a changé")
        // L'app redémarre : le reste, sans rien relire de ce qui est appliqué.
        val restarted = b.backend(key)
        val third = restarted.pull(second.cursor, max = 10)
        assertEquals(entries.drop(20), third.envelopes)
        assertEquals(listOf(recent), restarted.pull(third.cursor, max = 10).envelopes)

        // Remplacé au milieu de la lecture : le nouveau, depuis le début.
        assertTrue(a.publishes(entries.drop(5), until.plusSeconds(60)))
        assertEquals(entries.subList(5, 15), b.backend.pull(first.cursor, max = 10).envelopes)
    }

    @Test
    fun `the space taken online counts the snapshot, asked once`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        b.pullAll()
        assertEquals(0, b.backend.onlineBytes())
        assertTrue(a.publishes(listOf(heavy(a)), Instant.now().minusSeconds(3600)))
        val (sha, photo) = photo(1000)
        a.backend.putPhoto(sha, photo)
        val (_, cursor) = b.pullAll()
        b.backend.photos()
        assertEquals(3_000_000 + b.backend.photoBytes(), b.backend.onlineBytes())
        val next = b.backend(key)
        next.pull(cursor)
        b.requests.clear()
        assertEquals(b.backend.onlineBytes(), next.onlineBytes())
        assertEquals(emptyList(), b.requests)
    }

    /** Publie sans demander si tout le monde a lu jusque-là : pour essayer le reste. */
    private suspend fun Phone.publishes(entries: List<SyncEnvelope>, until: Instant, refused: Set<String> = emptySet()) =
        backend.publishSnapshot(entries, until, refused) { true }

    /** Toute une série de lectures, page par page, depuis [cursor]. */
    private suspend fun Phone.pullAll(cursor: SyncCursor? = null): Pair<List<SyncEnvelope>, SyncCursor?> {
        val all = mutableListOf<SyncEnvelope>()
        var position = cursor
        do {
            val page = backend.pull(position, max = 500)
            all += page.envelopes
            position = page.cursor
        } while (page.more)
        return all to backend.saved(checkNotNull(position))
    }

    /** 250 entrées arrivées une par seconde depuis [from]. */
    private fun longHistory(from: Instant): List<SyncEnvelope> {
        val history = List(250) { a.entry("Resto $it") }
        val writes = history.mapIndexed { i, entry ->
            Write(
                "$root/journal/${entry.id}",
                mapOf(
                    "authorId" to entry.authorId,
                    "deviceId" to a.uid,
                    "hlc" to entry.hlc,
                    "schemaVersion" to 1,
                    "body" to seal(entry),
                    "receivedAt" to from.plusSeconds(i.toLong()),
                ),
            )
        }
        assertEquals(200, emulator.console.commit(*writes.toTypedArray()))
        return history
    }

    /** AJI-116 : coupé juste après la dernière page, avant d'avoir enregistré sa position. */
    @Test
    fun `a pull cut after its last page, then a compaction, loses nothing`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        val daysAgo = Instant.now().minusSeconds(3 * 86_400)
        val history = longHistory(daysAgo)
        a.pullAll()
        val first = b.backend.pull(null, max = 100)
        val second = b.backend.pull(first.cursor, max = 100)
        val last = b.backend.pull(second.cursor, max = 100)
        assertEquals(listOf(100, 100, 50), listOf(first, second, last).map { it.envelopes.size })
        assertFalse("commit" in b.requests, "rien n'est dit lu tant que la position n'est pas enregistrée")
        assertNull(a.backend.compactionPoint(), "la compaction attend")

        // Même si le journal est effacé quand même, la reprise s'en aperçoit et lit l'instantané.
        assertTrue(a.publishes(history, daysAgo.plusSeconds(3600)))
        a.backend.purgeCovered(500)
        assertEquals(0, emulator.console.below(root).count { "/journal/" in it })
        val (resumed, position) = b.pullAll(second.cursor)
        assertEquals(history.toSet(), (first.envelopes + second.envelopes + resumed).toSet())
        assertNotNull(a.backend.compactionPoint(), "b a tout lu, et l'a dit")
        assertEquals(emptyList(), b.pullAll(position).first, "l'instantané n'est pas relu")
    }

    @Test
    fun `a pull cut into pages goes on where it was when the snapshot stops before it`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        val daysAgo = Instant.now().minusSeconds(3 * 86_400)
        val history = longHistory(daysAgo)
        val first = b.backend.pull(null, max = 100)
        assertTrue(a.publishes(history.take(50), daysAgo.plusSeconds(50)))
        assertEquals(history.drop(100).toSet(), b.pullAll(first.cursor).first.toSet())
    }

    @Test
    fun `not being able to say what was read is no failure, and is said again next time`() = runTest {
        val (_, cursor) = a.pullAll()
        val read = b.backend.pull(null).cursor
        b.network = Network.REQUEST_LOST
        assertEquals(read, b.backend.saved(read))
        b.network = Network.OK
        assertTrue(b.backend.saved(read) != read)
        assertEquals(cursor, a.backend.saved(cursor!!), "déjà dit : pas d'autre écriture avant six heures")
    }

    @Test
    fun `a new phone reads the snapshot, then only what came after, in a few reads whatever the history`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        // Une longue histoire, arrivée il y a une heure : le même resto renommé 1 500 fois, et un autre jamais touché.
        val hourAgo = Instant.now().minusSeconds(3 * 3600)
        val history = List(1500) { a.entry("Nom $it", at = hourAgo.plusMillis(it.toLong())) }
        history.chunked(300).forEach { batch ->
            val writes = batch.map { entry ->
                Write(
                    "$root/journal/${entry.id}",
                    mapOf(
                        "authorId" to entry.authorId,
                        "deviceId" to a.uid,
                        "hlc" to entry.hlc,
                        "schemaVersion" to 1,
                        "body" to seal(entry),
                        "receivedAt" to hourAgo,
                    ),
                )
            }
            assertEquals(200, emulator.console.commit(*writes.toTypedArray()))
        }
        assertNull(a.backend.compactionPoint(), "personne n'a encore dit où il en est")
        val (readByB, _) = b.pullAll()
        assertEquals(1500, readByB.size)
        assertNull(a.backend.compactionPoint(), "le propriétaire n'a pas encore tout lu")
        a.pullAll()
        val point = assertNotNull(a.backend.compactionPoint())
        assertTrue(point > hourAgo, "tout le monde a lu l'histoire")

        // Ce qui compte encore : le dernier nom. Le reste est remplacé.
        val kept = listOf(history.last())
        assertTrue(a.backend.publishSnapshot(kept, point))
        assertFalse(b.publishes(kept, point.plusSeconds(1)), "seul le propriétaire publie")
        assertNull(a.backend.compactionPoint(), "rien de plus à couvrir")
        val recent = a.entry("Après l'instantané")
        a.backend.push(listOf(recent))

        assertEquals(500, a.backend.purgeCovered(500))
        assertEquals(500, a.backend.purgeCovered(500))
        assertEquals(500, a.backend.purgeCovered(500))
        assertEquals(0, a.backend.purgeCovered(500), "il ne reste que l'entrée d'après")
        assertEquals(1, emulator.console.below(root).count { "/journal/" in it })

        val c = Phone()
        c.requests.clear()
        val (readByC, cursor) = c.pullAll()
        assertEquals(kept + recent, readByC)
        assertTrue(c.requests.size <= 6, "${c.requests} : instantané, morceaux, entrées récentes, où il en est")
        // Le téléphone qui le suit ne relit pas l'instantané.
        val next = a.entry("Encore après")
        a.backend.push(listOf(next))
        assertEquals(listOf(next), c.pullAll(cursor).first)
        assertEquals(listOf(history.last(), recent, next), b.pullAll().first, "depuis le début : l'instantané et ce qui suit")
        assertTrue(c.backend.proves { it == history.last() }, "un téléphone qui connaît l'instantané reconnaît le carnet")
        assertTrue(c.backend.opensJournal())
    }

    @Test
    fun `a phone that never said how far it read holds the compaction back`() = runTest {
        assertEquals(200, emulator.console.commit(Write(root, mapOf("ownerId" to a.member, "createdAt" to ServerTime))))
        a.pullAll()
        b.pullAll()
        val point = assertNotNull(a.backend.compactionPoint())
        val lowest = FirebaseNotebook(notebook, a, a.firestore).devices().minOf { assertNotNull(it.seenUntil) }
        assertTrue(point < lowest && point <= Instant.now().minusSeconds(3600), "une heure de marge, même si tout le monde a tout lu")
        assertFalse(a.backend.publishSnapshot(emptyList(), lowest.plusMillis(1)), "pas plus loin que le moins avancé")
        val silent = Phone()
        assertNull(a.backend.compactionPoint(), "un nouveau, ou une ancienne version de l'app")
        assertFalse(a.publishes(emptyList(), point.plusSeconds(3600)), "pas au-delà de maintenant")
        val devices = FirebaseNotebook(notebook, a, a.firestore).devices().associate { it.uid to it.seenUntil }
        assertEquals(setOf(silent.uid), devices.filterValues { it == null }.keys, "l'écran sait lequel")
        // Entré juste après le calcul du point : relu avant de publier, et rien ne reste en ligne (AJI-121).
        assertFalse(a.backend.publishSnapshot(listOf(a.entry()), point), "un téléphone n'a encore rien lu")
        assertEquals(emptyList(), snapshotDocuments())
        FirebaseNotebook(notebook, a, a.firestore).remove(silent.uid)
        assertNotNull(a.backend.compactionPoint(), "retiré, il ne retient plus rien (AJI-118)")
    }

    @Test
    fun `a pull cut into pages resumes after the last document, reading each one once`() = runTest {
        val sent = List(250) { a.entry("Resto $it") }
        assertEquals(emptySet(), a.backend.push(sent))
        b.requests.clear()

        val pages = mutableListOf<PullResult>()
        var cursor: SyncCursor? = null
        do {
            // Un nouveau transport à chaque page : comme une synchro coupée puis reprise avec la position sauvée.
            val page = b.backend(key).pull(cursor, max = 100)
            pages += page
            cursor = page.cursor
        } while (page.more)

        assertEquals(listOf(100, 100, 50), pages.map { it.envelopes.size })
        assertEquals(sent.toSet(), pages.flatMap { it.envelopes }.toSet())
        assertEquals(3, b.requests.count { it == "runQuery" }, "chaque document lu une seule fois")
        assertEquals(emptyList(), b.backend.pull(cursor).envelopes, "rien de rendu deux fois après la série")

        val next = a.entry("Après")
        a.backend.push(listOf(next))
        assertEquals(listOf(next), b.backend.pull(cursor).envelopes)
    }

    @Test
    fun `an entry stamped before our last read but visible after it is not skipped`() = runTest {
        a.backend.push(listOf(a.entry()))
        val first = b.backend.pull(null)
        val late = a.entry("En retard")
        assertEquals(200, raw(a, late, seal(late), receivedAt = Instant.now().minusSeconds(280)))

        val next = b.backend.pull(first.cursor)
        assertEquals(listOf(late), next.envelopes)
        assertEquals(emptyList(), b.backend.pull(next.cursor).envelopes)
    }

    @Test
    fun `two phones writing at the same time while a third reads lose nothing`() = runTest {
        val reader = Phone()
        val written = listOf(a, b).map { phone -> phone to List(60) { phone.entry("$it") } }
        val read = mutableListOf<SyncEnvelope>()
        val writers = written.map { (phone, entries) ->
            async(kotlinx.coroutines.Dispatchers.IO) { entries.chunked(4).forEach { phone.backend.push(it) } }
        }
        var cursor: SyncCursor? = null
        while (true) {
            val done = writers.all { it.isCompleted }
            val page = reader.backend.pull(cursor)
            read += page.envelopes
            cursor = page.cursor
            if (done) break
        }
        writers.awaitAll()
        assertEquals(written.flatMap { it.second }.map { it.id }.sorted(), read.map { it.id }.sorted())
    }

    @Test
    fun `a cut connection neither loses nor doubles entries`() = runTest {
        val entries = List(5) { a.entry("$it") }
        a.network = Network.REQUEST_LOST
        assertFailsWith<IOException> { a.backend.push(entries) }
        a.network = Network.REPLY_LOST
        assertFailsWith<IOException> { a.backend.push(entries) }

        a.network = Network.OK
        val more = entries + a.entry("de plus")
        assertEquals(emptySet(), a.backend.push(more))
        assertEquals(more.toSet(), b.backend.pull(null).envelopes.also { assertEquals(6, it.size) }.toSet())
    }

    @Test
    fun `entries the server refuses are held back and do not block the others`() = runTest {
        val good = List(7) { a.entry("$it") }
        val future = a.entry("2030", at = Instant.now().plusSeconds(3 * 86_400))
        val stranger = b.entry("sous un autre nom")
        val huge = a.entry("x".repeat(200_000))
        val batch = good.take(3) + future + good.drop(3).take(2) + stranger + huge + good.drop(5)
        assertEquals(setOf(future.id, stranger.id, huge.id), a.backend.push(batch))
        assertEquals(good.map { it.id }.toSet(), b.backend.pull(null).envelopes.map { it.id }.toSet())
    }

    @Test
    fun `a removed phone is told so`() = runTest {
        a.backend.push(listOf(a.entry()))
        a.revoke()
        assertFailsWith<AccessRefusedException> { a.backend.push(listOf(a.entry())) }
        assertFailsWith<AccessRefusedException> { a.backend.pull(null) }
        assertFailsWith<AccessRefusedException> { a.backend.photos() }
        val (sha, bytes) = photo(10)
        assertFailsWith<AccessRefusedException> { a.backend.putPhoto(sha, bytes) }
    }

    @Test
    fun `a whole notebook goes through in a few requests`() = runTest(timeout = kotlin.time.Duration.parse("2m")) {
        val entries = List(2_307) { a.entry("resto $it " + "x".repeat(330)) }
        entries.chunked(500).forEach { assertEquals(emptySet(), a.backend.push(it)) }
        assertTrue(a.requests.size <= 15, "${a.requests.size} demandes")
        val pulled = b.backend.pull(null)
        b.backend.saved(pulled.cursor)
        assertEquals(entries.map { it.id }.sorted(), pulled.envelopes.map { it.id }.sorted())
        // Plus l'instantané éventuel, lu au début, et « tout lu jusque-là », dit à la fin (AJI-110).
        assertEquals(26, b.requests.size)
    }

    @Test
    fun `damaged or forged entries are counted once and skipped`() = runTest {
        val good = a.entry()
        a.backend.push(listOf(good))
        assertEquals(200, raw(a, a.entry(), byteArrayOf(1, 2, 3)))
        val sealed = a.entry()
        assertEquals(200, raw(a, sealed.copy(id = uuidV7()), seal(sealed)), "présentée sous un autre identifiant")

        val pulled = b.backend.pull(null)
        assertEquals(listOf(good), pulled.envelopes)
        assertEquals(2, pulled.rejected)
        assertEquals(0, b.backend.pull(pulled.cursor).rejected)
    }

    @Test
    fun `an entry from a newer version is set aside without stopping the others, and read again after an update`() = runTest {
        val before = a.entry("Avant")
        a.backend.push(listOf(before))
        val newer = a.entry()
        assertEquals(200, raw(a, newer, seal(newer).also { it[0] = 2 }))
        val after = a.entry("Après")
        a.backend.push(listOf(after))

        val first = b.backend.pull(null)
        assertEquals(setOf(before, after), first.envelopes.toSet())
        assertEquals(1, first.newer)
        assertEquals(0, first.rejected)

        // Toujours signalée, sans la relire : cette version ne saura pas plus la lire.
        b.requests.clear()
        val again = b.backend.pull(first.cursor)
        assertEquals(emptyList(), again.envelopes)
        assertEquals(1, again.newer)
        assertEquals(1, b.requests.count { it == "batchGet" }, "seulement l'instantané éventuel")

        // Une app plus récente relit ce qu'une plus ancienne a mis de côté : ici une entrée qu'elle sait lire.
        val readable = a.entry("Gardée par une vieille version")
        a.backend.push(listOf(readable))
        val older = SyncCursor(again.cursor.value.replace("!${NotebookCipher.FORMAT_VERSION} ", "!0 ") + "\n!0 ${readable.id}")
        b.requests.clear()
        val updated = b.backend.pull(older)
        assertEquals(listOf(readable), updated.envelopes)
        assertEquals(1, updated.newer, "l'entrée de version 2 reste de côté")
        assertEquals(2, b.requests.count { it == "batchGet" }, "l'instantané éventuel, puis les entrées mises de côté")
        assertEquals(0, b.backend.pull(updated.cursor).envelopes.size)
    }

    @Test
    fun `a newer photo is told apart from a damaged one`() = runTest {
        val (sha, bytes) = photo(100)
        a.backend.putPhoto(sha, bytes)
        val name = NotebookCipher(key, notebook).photoName(sha)
        val sealed = NotebookCipher(key, notebook).sealPhoto(sha, bytes).also { it[0] = 2 }
        assertEquals(200, emulator.console.commit(Write("$root/photos/$name/parts/0", mapOf("data" to sealed))))
        assertFailsWith<NewerCipherFormatException> { b.backend.getPhoto(sha) }
    }

    @Test
    fun `a key is recognised by opening the journal, even when an entry is damaged`() = runTest {
        val stranger = b.backend(NotebookKey.generate())
        assertTrue(stranger.opensJournal(), "rien à ouvrir")
        assertEquals(200, raw(a, a.entry(), byteArrayOf(1, 2, 3)))
        a.backend.push(listOf(a.entry()))
        assertTrue(b.backend.opensJournal())
        assertFalse(stranger.opensJournal())
    }

    @Test
    fun `nothing readable reaches the server`() = runTest {
        val entry = a.entry("Chez Lu")
        val (sha, bytes) = photo(100)
        a.backend.push(listOf(entry))
        a.backend.putPhoto(sha, bytes)
        val stored = emulator.console.fields("$root/journal/${entry.id}")
        val body = java.util.Base64.getDecoder().decode(stored.value("body", "bytesValue"))
        // Le nom entier : deux octets chiffrés au hasard peuvent former « Lu » (une fois sur quelques centaines).
        assertFalse("Chez Lu" in body.decodeToString())
        assertEquals(404, emulator.console.get("$root/photos/$sha"))
        assertTrue(b.backend(NotebookKey.generate()).pull(null).let { it.envelopes.isEmpty() && it.rejected == 1 }, "autre clé")
    }

    // --- Photos ---

    @Test
    fun `a photo in one or several parts comes back identical`() = runTest {
        for (size in listOf(1, 300_000, 999_971, 999_972, 2_500_000)) {
            val (sha, bytes) = photo(size)
            a.backend.putPhoto(sha, bytes)
            assertContentEquals(bytes, b.backend.getPhoto(sha), "$size octets")
        }
        assertEquals(shas, b.backend.photos())
        assertEquals(b.backend.photoBytes(), a.backend.also { it.photos() }.photoBytes())
        assertTrue(b.backend.photoBytes() > 4_799_944)
        assertNull(b.backend.getPhoto("ab".repeat(32)))
        assertNull(b.backend.getPhoto("../journal"))
        assertFailsWith<IllegalArgumentException> { a.backend.putPhoto(shas.first(), "autre".encodeToByteArray()) }
        val (big, bytes) = photo(5_000_000)
        assertFailsWith<PhotoRefusedException> { a.backend.putPhoto(big, bytes) }
    }

    @Test
    fun `a photo is erased by any phone, then put back`() = runTest {
        val (sha, bytes) = photo(1_200_000)
        a.backend.putPhoto(sha, bytes)
        assertEquals(setOf(sha), b.backend.photos())
        b.backend.deletePhoto(sha)
        b.backend.deletePhoto(sha)
        assertEquals(emptySet(), a.backend.photos())
        assertNull(a.backend.getPhoto(sha))
        assertEquals(0, a.backend.photoBytes())

        a.backend.putPhoto(sha, bytes)
        assertEquals(setOf(sha), b.backend.photos())
        assertContentEquals(bytes, b.backend.getPhoto(sha))
        assertFailsWith<IllegalArgumentException> { a.backend.deletePhoto("../journal") }
    }

    @Test
    fun `two phones doing the same thing to a photo, or a lost reply, are no trouble`() = runTest {
        val (sha, bytes) = photo(1_200_000)
        a.network = Network.REPLY_LOST
        assertFailsWith<IOException> { a.backend.putPhoto(sha, bytes) }
        a.network = Network.OK
        a.backend.putPhoto(sha, bytes)
        b.backend.putPhoto(sha, bytes)
        assertContentEquals(bytes, a.backend.getPhoto(sha))

        a.backend.photos()
        b.backend.deletePhoto(sha)
        a.backend.deletePhoto(sha)
        assertEquals(emptySet(), a.backend.photos())
    }

    @Test
    fun `the photo list survives a restart and is read again when lost`() = runTest {
        val (sha, bytes) = photo(10)
        a.backend.putPhoto(sha, bytes)
        assertEquals(setOf(sha), b.backend.photos())
        assertEquals(setOf(sha), b.backend(key).photos())
        b.memory.text = "illisible"
        assertEquals(setOf(sha), b.backend.photos())
    }
}
