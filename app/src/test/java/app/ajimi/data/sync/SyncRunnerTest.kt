package app.ajimi.data.sync

import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.PullResult
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.SyncCursor
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NewerCipherFormatException
import app.ajimi.sync.firebase.AccessRefusedException
import app.ajimi.sync.firebase.AccountLostException
import app.ajimi.sync.firebase.FirebaseUnavailableException
import app.ajimi.sync.firebase.QuotaReachedException
import app.ajimi.sync.firebase.SetupRefusedException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le choix du transport et ce que les Réglages en disent. */
@RunWith(RobolectricTestRunner::class)
class SyncRunnerTest {
    private val me = UuidV7.generate()
    private val other = UuidV7.generate()
    private val phone = TestNotebook(UuidV7.generate(), me)
    private val folder = InMemorySyncBackend()
    private val firebase = OwnEntriesOnly()
    private var failure: Exception? = null
    private val runner = phone.syncRunner(
        object : SyncTransports {
            override suspend fun current(notebook: NotebookStatus.Configured): SyncTransport {
                failure?.let { throw it }
                val onFirebase = phone.meta.observe(MetaKey.SYNC_TRANSPORT).first() != null
                return if (onFirebase) SyncTransport(firebase, true) { setOf(me) } else SyncTransport(folder, false, null)
            }

            override suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) {
                failure?.let { throw it }
            }
        },
    )

    /** Comme les règles de Firebase : un lot qui contient l'entrée d'un autre membre est refusé. */
    private inner class OwnEntriesOnly(private val inner: SyncBackend = InMemorySyncBackend()) : SyncBackend by inner {
        val received = mutableListOf<SyncEnvelope>()
        override suspend fun push(envelopes: List<SyncEnvelope>): Set<String> {
            if (envelopes.any { it.authorId != me }) throw AccessRefusedException()
            received += envelopes
            return inner.push(envelopes)
        }
        override suspend fun pull(since: SyncCursor?): PullResult = inner.pull(since)
    }

    @AfterTest
    fun close() = phone.close()

    private suspend fun TestNotebook.name(type: EntityType, id: String, name: String) =
        session.patch(type, id, mapOf("name" to JsonPrimitive(name)))

    private suspend fun twoMembers() {
        phone.start()
        phone.name(EntityType.MEMBER, me, "Aki")
        phone.name(EntityType.RESTAURANT, "r1", "Chez Lu")
        TestNotebook(phone.notebookId, other).use { b ->
            b.start()
            b.name(EntityType.MEMBER, other, "Basile")
            b.name(EntityType.RESTAURANT, "r2", "Le Bol")
            folder.push(
                b.db.journalDao().pending(10).map {
                    with(app.ajimi.data.journal.RoomJournalPersistence) { EnvelopeCodec.encode(it.toEntry()) }
                },
            )
        }
        assertTrue(runner.run())
    }

    @Test
    fun `firebase gets all my entries, only mine, and the missing member is named`() = runTest {
        twoMembers()
        assertNull(runner.useFirebase("projet", "cle"))
        assertTrue(runner.run())

        assertEquals(2, firebase.received.size)
        assertEquals(setOf(me), firebase.received.map { it.authorId }.toSet())
        assertEquals(listOf("Basile"), assertIs<SyncStatus.Done>(runner.status.value).absent)
        assertTrue(runner.onFirebase().first())
    }

    @Test
    fun `back to the folder, everything done meanwhile arrives there`() = runTest {
        twoMembers()
        runner.useFirebase("projet", "cle")
        phone.name(EntityType.RESTAURANT, "r3", "Pendant Firebase")
        runner.run()
        runner.useFolder()
        assertTrue(runner.run())

        assertFalse(runner.onFirebase().first())
        assertEquals(5, folder.pull(null).envelopes.size)
        assertEquals(emptyList(), assertIs<SyncStatus.Done>(runner.status.value).absent)
    }

    @Test
    fun `a failed switch changes nothing`() = runTest {
        twoMembers()
        val cursor = phone.meta.observe(MetaKey.SYNC_CURSOR).first()
        for ((error, expected) in listOf(
            IllegalArgumentException() to SyncFailure.INVALID_CONFIG,
            NotebookNotAllowedException() to SyncFailure.NOT_ALLOWED,
            SetupRefusedException() to SyncFailure.SETUP,
            IOException() to SyncFailure.NETWORK,
        )) {
            failure = error
            assertEquals(expected, runner.useFirebase("projet", "cle"))
        }
        assertFalse(runner.onFirebase().first())
        assertEquals(cursor, phone.meta.observe(MetaKey.SYNC_CURSOR).first())
        assertEquals(emptyList(), phone.db.journalDao().pending(10))
    }

    @Test
    fun `each failure is told apart`() = runTest {
        twoMembers()
        suspend fun reason(error: Exception): SyncFailure {
            failure = error
            assertFalse(runner.run())
            return assertIs<SyncStatus.Failed>(runner.status.value).reason
        }
        assertEquals(SyncFailure.FOLDER, reason(IOException()))
        assertEquals(SyncFailure.FOLDER, reason(SecurityException()))
        failure = null
        runner.useFirebase("projet", "cle")
        assertEquals(SyncFailure.NETWORK, reason(IOException()))
        assertEquals(SyncFailure.NETWORK, reason(FirebaseUnavailableException("503")))
        assertEquals(SyncFailure.QUOTA, reason(QuotaReachedException()))
        assertEquals(SyncFailure.REMOVED, reason(AccessRefusedException()))
        assertEquals(SyncFailure.ACCOUNT_LOST, reason(AccountLostException()))
        assertEquals(SyncFailure.UPDATE_NEEDED, reason(NewerCipherFormatException()))
    }
}
