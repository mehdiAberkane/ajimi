package app.ajimi.sync.firebase

import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** La création du carnet en ligne, sur l'émulateur et avec les vraies règles d'accès. */
class FirebaseNotebookTest {
    private val emulator = FirestoreEmulator()
    private val id = uuidV7()
    private val owner = uuidV7()

    private inner class Phone(val uid: String = "compte-" + UUID.randomUUID()) : TokenSource {
        var loseReply = false
        var requestsLeft = Int.MAX_VALUE
        val notebook = run {
            val http = FirebaseHttp { url, type, token, body ->
                if (requestsLeft-- <= 0) throw IOException("coupure")
                UrlConnectionFirebaseHttp.send(url, type, token, body).also { if (loseReply) throw IOException("coupure") }
            }
            val config = FirebaseConfig(FirestoreEmulator.PROJECT, "cle-de-test-0123456789")
            FirebaseNotebook(id, this, Firestore(config, this, http, "http://${emulator.host}"))
        }

        override suspend fun uid() = uid
        override suspend fun token(rejected: String?) = emulator.unsignedToken(uid)
    }

    private fun uuidV7() = UUID.randomUUID().toString().replaceRange(14, 15, "7")

    private fun open() = assertEquals(200, emulator.console.commit(Write("openings/$id", emptyMap())))

    private fun device(uid: String, member: String, revoked: Boolean = false) = assertEquals(
        200,
        emulator.console.commit(
            Write(
                "notebooks/$id/devices/$uid",
                mapOf("memberId" to member, "invite" to null, "joinedAt" to ServerTime, "revokedAt" to if (revoked) ServerTime else null),
            ),
        ),
    )

    @Test
    fun `a notebook is refused until it is expected`() = runTest {
        val phone = Phone()
        assertFalse(phone.notebook.found(owner))
        open()
        assertTrue(phone.notebook.found(owner))
        assertEquals(setOf(owner), phone.notebook.members())
    }

    @Test
    fun `founding again after a lost reply is harmless`() = runTest {
        open()
        val phone = Phone()
        phone.loseReply = true
        assertFailsWith<IOException> { phone.notebook.found(owner) }
        phone.loseReply = false
        assertTrue(phone.notebook.found(owner))
        assertTrue(phone.notebook.found(owner))
    }

    @Test
    fun `nobody takes over a notebook already founded`() = runTest {
        open()
        assertTrue(Phone().notebook.found(owner))
        val stranger = Phone()
        assertFalse(stranger.notebook.found(uuidV7()))
        assertFalse(stranger.notebook.found(owner))
        assertFailsWith<AccessRefusedException> { stranger.notebook.members() }
    }

    @Test
    fun `an invitation lets one phone in, as that member only`() = runTest {
        open()
        val a = Phone()
        assertTrue(a.notebook.found(owner))
        val member = uuidV7()
        val code = a.notebook.invite(member)
        val b = Phone()
        assertFalse(b.notebook.join(uuidV7(), code), "pour un autre membre")
        b.loseReply = true
        assertFailsWith<IOException> { b.notebook.join(member, code) }
        b.loseReply = false
        assertTrue(b.notebook.join(member, code), "reprise après une réponse perdue")
        assertFalse(Phone().notebook.join(member, code), "déjà utilisée")

        assertEquals(owner, b.notebook.ownerId())
        assertEquals(listOf(a.uid to owner, b.uid to member), b.notebook.devices().map { it.uid to it.memberId })
        assertFailsWith<AccessRefusedException> { b.notebook.invite(uuidV7()) }
        assertTrue(Phone().notebook.join(member, b.notebook.invite(member)), "un deuxième téléphone à soi")
    }

    @Test
    fun `a phone whose clock is ahead can still invite`() = runTest {
        open()
        val a = Phone()
        assertTrue(a.notebook.found(owner))
        val member = uuidV7()
        val code = a.notebook.invite(member, now = Instant.now().plusSeconds(3 * 86_400))
        assertTrue(Phone().notebook.join(member, code))
    }

    @Test
    fun `a removed phone is out, and only those allowed remove it`() = runTest {
        open()
        val a = Phone()
        assertTrue(a.notebook.found(owner))
        val member = uuidV7()
        val b = Phone()
        assertTrue(b.notebook.join(member, a.notebook.invite(member)))

        assertFailsWith<AccessRefusedException> { b.notebook.remove(a.uid) }
        a.notebook.remove(b.uid)
        a.notebook.remove(b.uid)
        assertEquals(listOf(a.uid), a.notebook.devices().map { it.uid })
        assertFailsWith<AccessRefusedException> { b.notebook.devices() }
        assertFalse(b.notebook.join(member, a.notebook.invite(member)), "le même compte ne revient pas")
    }

    private fun fill(entries: Int) {
        val photos = (0 until 120).flatMap { n ->
            val photo = "notebooks/$id/photos/" + "%064x".format(n)
            val size = if (n == 0) 2_500_000 else 10
            val parts = (0 until FirebaseSyncBackend.partCount(size)).map { Write("$photo/parts/$it", mapOf("data" to byteArrayOf(1))) }
            parts + Write(photo, mapOf("size" to size, "removed" to false, "changedAt" to ServerTime))
        }
        val journal = (0 until entries).map { Write("notebooks/$id/journal/${uuidV7()}", mapOf("receivedAt" to ServerTime)) }
        assertEquals(200, emulator.console.commit(*(photos + journal).toTypedArray()))
    }

    @Test
    fun `the owner erases everything, and an interruption is picked up`() = runTest {
        open()
        val a = Phone()
        assertTrue(a.notebook.found(owner))
        val member = uuidV7()
        val b = Phone()
        assertTrue(b.notebook.join(member, a.notebook.invite(member)))
        a.notebook.invite(uuidV7())
        fill(entries = 230)

        assertFailsWith<AccessRefusedException> { a.notebook.erase() }
        assertTrue(emulator.console.below("notebooks/$id").count { "/journal/" in it } == 230, "pas fermé : rien n'est effacé")
        assertFailsWith<AccessRefusedException> { b.notebook.close() }
        a.notebook.close()
        a.notebook.close()

        // Coupé après quelques demandes, autant de fois qu'il faut.
        var cuts = 0
        // Assez pour passer toutes les lectures du début et finir par le dernier effacement.
        while (cuts < 100) {
            a.requestsLeft = 10
            try {
                a.notebook.erase()
                break
            } catch (_: IOException) {
                cuts++
            }
        }
        assertTrue(cuts > 1)
        assertEquals(emptyList(), emulator.console.below("notebooks/$id"))
        assertEquals(404, emulator.console.get("notebooks/$id"))
        assertEquals(404, emulator.console.get("openings/$id"))
        assertFailsWith<AccessRefusedException> { b.notebook.devices() }
    }

    @Test
    fun `erasing also takes the parts of a photo marked removed but left in place`() = runTest {
        open()
        val a = Phone()
        assertTrue(a.notebook.found(owner))
        val photo = "notebooks/$id/photos/" + "%064x".format(7)
        val parts = (0 until 5).map { Write("$photo/parts/$it", mapOf("data" to byteArrayOf(1))) }
        // Comme un membre qui l'aurait marquée retirée sans effacer ses morceaux, ce que les règles laissent faire.
        assertEquals(
            200,
            emulator.console.commit(
                *(
                    parts +
                        Write(photo, mapOf("size" to 4_500_000, "removed" to true, "changedAt" to ServerTime))
                    ).toTypedArray(),
            ),
        )

        a.notebook.close()
        a.notebook.erase()
        assertEquals(emptyList(), emulator.console.below("notebooks/$id"))
        assertEquals(404, emulator.console.get("$photo/parts/4"))
    }

    /** AJI-117 : ils n'ont pas de fiche, donc ne sont dans aucune liste. */
    @Test
    fun `erasing also takes the parts of a snapshot never published`() = runTest {
        open()
        val a = Phone()
        assertTrue(a.notebook.found(owner))
        val cut = uuidV7()
        val part = "notebooks/$id/snapshots/$cut/parts/0"
        assertEquals(200, emulator.console.commit(Write(part, mapOf("data" to byteArrayOf(1)))))
        a.notebook.close()
        a.notebook.erase(setOf(cut))
        assertEquals(404, emulator.console.get(part))
        assertEquals(emptyList(), emulator.console.below("notebooks/$id"))
    }

    @Test
    fun `the owner removes a member with all their phones, once and for good`() = runTest {
        open()
        val a = Phone()
        assertTrue(a.notebook.found(owner))
        val member = uuidV7()
        val b = Phone()
        assertTrue(b.notebook.join(member, a.notebook.invite(member)))
        val c = Phone()
        assertTrue(c.notebook.join(member, b.notebook.invite(member)))
        assertFailsWith<AccessRefusedException> { b.notebook.removeMember(owner) }
        assertFailsWith<AccessRefusedException> { a.notebook.removeMember(owner) }

        a.notebook.removeMember(member)
        a.notebook.removeMember(member)
        assertEquals(setOf(member), a.notebook.removedMembers())
        assertEquals(setOf(owner), a.notebook.members())
        assertFailsWith<AccessRefusedException> { c.notebook.devices() }
        assertFailsWith<AccessRefusedException> { c.notebook.invite(member) }

        // L'effacement emporte aussi la liste des retirés.
        a.notebook.close()
        a.notebook.erase()
        assertEquals(emptyList(), emulator.console.below("notebooks/$id"))
    }

    @Test
    fun `members are those with a phone still there`() = runTest {
        open()
        val phone = Phone()
        assertTrue(phone.notebook.found(owner))
        val here = uuidV7()
        device("compte-ici", here)
        device("compte-ici-ancien", here, revoked = true)
        device("compte-retire", uuidV7(), revoked = true)
        assertEquals(setOf(owner, here), phone.notebook.members())
    }
}
