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
        val notebook = run {
            val http = FirebaseHttp { url, type, token, body ->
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
