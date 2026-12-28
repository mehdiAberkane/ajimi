package app.ajimi.data.sync

import app.ajimi.data.NoTransports
import app.ajimi.data.TestNotebook
import app.ajimi.data.journal.RoomJournalPersistence.Companion.toEntry
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.FirebaseInvitation
import app.ajimi.domain.notebook.Invitation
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
import app.ajimi.sync.firebase.SnapshotTooLargeException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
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
    private var linked = false
    private var eraseFailure: Exception? = null
    private var lastKnown: KnownEntries? = null
    private var erased = 0
    private val threads = mutableListOf<String>()
    private val runner = phone.syncRunner(
        object : NoTransports() {
            override suspend fun current(notebook: NotebookStatus.Configured): SyncTransport {
                threads += Thread.currentThread().name
                failure?.let { throw it }
                val onFirebase = phone.meta.observe(MetaKey.SYNC_TRANSPORT).first() != null
                return if (onFirebase) SyncTransport(firebase, true, { setOf(me) }, { 900_000_000 }) else SyncTransport(folder, false, null)
            }

            override suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) {
                threads += Thread.currentThread().name
                failure?.let { throw it }
            }

            override suspend fun joinFirebase(notebookId: String, invitation: FirebaseInvitation, known: KnownEntries?) {
                lastKnown = known
                failure?.let { throw it }
                linked = true
            }

            override suspend fun isLinkedToFirebase(notebookId: String) = linked

            override suspend fun recoverFirebase(notebook: NotebookStatus.Configured, access: String, known: KnownEntries?) {
                lastKnown = known
                failure?.let { throw it }
                linked = true
            }

            override suspend fun eraseFirebase(notebookId: String) {
                eraseFailure?.let { throw it }
                erased++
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
    fun `a sync started from the screen runs away from the caller's thread`() = runTest {
        val pool = Executors.newSingleThreadExecutor { Thread(it, "synchro-ajimi") }
        try {
            runner.work = pool.asCoroutineDispatcher()
            twoMembers()
            assertNull(runner.useFirebase("projet", "cle"))
            assertTrue(runner.run())
            assertEquals(listOf("synchro-ajimi"), threads.distinct())
            assertTrue(threads.size >= 3)
        } finally {
            pool.shutdown()
        }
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
    fun `a round trip folder - firebase - folder only resends and rereads what changed meanwhile`() = runTest {
        phone.meta.set(MetaKey.SYNC_FOLDER, "content://essai/dossier")
        twoMembers()
        val folderCursor = phone.meta.observe(MetaKey.SYNC_CURSOR).first()
        assertNull(runner.useFirebase("projet", "cle"))
        assertTrue(runner.run())
        assertEquals(2, firebase.received.size)
        val firebaseCursor = phone.meta.observe(MetaKey.SYNC_CURSOR).first()

        phone.name(EntityType.RESTAURANT, "r3", "Pendant le dossier")
        runner.useFolder()
        assertEquals(folderCursor, phone.meta.observe(MetaKey.SYNC_CURSOR).first(), "le dossier reprend où il en était")
        assertEquals(listOf("r3"), phone.db.journalDao().pending(100).map { it.entityId }, "seul le nouveau part au dossier")
        assertTrue(runner.run())
        assertEquals(5, folder.pull(null).envelopes.size)

        linked = true
        assertTrue(runner.backToFirebase())
        assertEquals(firebaseCursor, phone.meta.observe(MetaKey.SYNC_CURSOR).first(), "Firebase reprend où il en était")
        assertEquals(listOf("r3"), phone.db.journalDao().pendingOf(me, 100).map { it.entityId }, "Firebase n'a pas encore r3")
        assertTrue(runner.run())
        assertEquals(3, firebase.received.size, "rien de renvoyé deux fois")
    }

    @Test
    fun `before any sync on firebase, leaving it counts every pending entry, to be safe`() = runTest {
        phone.meta.set(MetaKey.SYNC_FOLDER, "content://essai/dossier")
        twoMembers()
        assertNull(runner.useFirebase("projet", "cle"))
        // Pas de synchro sur Firebase : rien n'y est parti, et le repère ne saute rien.
        runner.useFolder()
        linked = true
        assertTrue(runner.backToFirebase())
        assertEquals(2, phone.db.journalDao().pendingOf(me, 100).size)
    }

    @Test
    fun `a new online notebook and an erased one start from scratch`() = runTest {
        phone.meta.set(MetaKey.SYNC_FOLDER, "content://essai/dossier")
        twoMembers()
        assertNull(runner.useFirebase("projet", "cle"))
        assertTrue(runner.run())
        assertNull(runner.eraseOnline())
        assertNull(ResumePoints.decode(phone.meta.observe(MetaKey.SYNC_RESUME).first())[ResumePoints.FIREBASE], "carnet effacé")
        assertNull(runner.useFirebase("projet", "cle"))
        assertNull(phone.meta.observe(MetaKey.SYNC_CURSOR).first())
        assertEquals(4, phone.db.journalDao().pending(100).size, "tout repart vers le nouveau carnet en ligne")
        assertEquals(mapOf(), ResumePoints.decode("pas du JSON"))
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

    private fun invitation(notebook: String, member: String) =
        Invitation(notebook, FirebaseInvitation(member, "c".repeat(22), "k".repeat(43), "demo-ajimi", "cle-de-test-0123456789", false))

    @Test
    fun `an invitation only works for this notebook and this member`() = runTest {
        twoMembers()
        assertEquals(SyncFailure.OTHER_MEMBER, runner.join(invitation(phone.notebookId, other)))
        assertEquals(SyncFailure.OTHER_MEMBER, runner.join(invitation(UuidV7.generate(), me)))
        failure = InvitationRefusedException()
        assertEquals(SyncFailure.INVITATION, runner.join(invitation(phone.notebookId, me)))
        failure = WrongKeyException()
        assertEquals(SyncFailure.WRONG_KEY, runner.join(invitation(phone.notebookId, me)))
        failure = OtherProjectException()
        assertEquals(SyncFailure.OTHER_PROJECT, runner.join(invitation(phone.notebookId, me)))
        failure = UnprovenNotebookException()
        assertEquals(SyncFailure.UNPROVEN, runner.join(invitation(phone.notebookId, me)))
        assertFalse(runner.onFirebase().first())

        // Ce téléphone a des entrées : il ne reconnaît en ligne que les siennes, à l'identique.
        val known = assertNotNull(lastKnown)
        val mine = phone.db.backupDao().journalAfter("", "", 100).map { EnvelopeCodec.encode(it.toEntry()) }.single { "Chez Lu" in it.body }
        assertTrue(known.has(mine))
        assertFalse(known.has(mine.copy(body = mine.body.replace("Chez Lu", "Chez Lou"))), "même entrée, autre contenu")
        assertFalse(known.has(mine.copy(hlc = mine.hlc.replaceFirst('0', '1'))))
        assertFalse(known.has(mine.copy(id = UuidV7.generate())))
        assertFalse(known.has(mine.copy(body = "pas du JSON")))

        failure = null
        assertFalse(runner.backToFirebase(), "pas encore entré")
        assertNull(runner.join(invitation(phone.notebookId, me)))
        assertTrue(runner.run())
        assertEquals(2, firebase.received.size)

        runner.useFolder()
        assertTrue(runner.backToFirebase())
        assertTrue(runner.onFirebase().first())
    }

    @Test
    fun `an invitation gives a new phone its notebook, unless it fails`() = runTest {
        failure = IOException()
        assertEquals(SyncFailure.NETWORK, runner.join(invitation(phone.notebookId, me)))
        assertNull(phone.meta.observe(MetaKey.NOTEBOOK_ID).first())
        failure = null
        assertNull(runner.join(invitation(phone.notebookId, me)))
        assertNull(lastKnown, "rien à prouver : ce téléphone n'a encore rien")
        assertEquals(phone.notebookId, phone.meta.observe(MetaKey.NOTEBOOK_ID).first())
        assertEquals(me, phone.meta.observe(MetaKey.MEMBER_ID).first())
    }

    @Test
    fun `a backup brings back online only the same member's phone without any sync`() = runTest {
        assertNull(runner.recover(me, "accès"), "pas de carnet")
        phone.start()
        assertNull(runner.recover(other, "accès"), "un autre membre")
        assertNull(runner.recover(null, "accès"))
        for ((error, expected) in listOf(
            IllegalArgumentException() to SyncFailure.INVALID_CONFIG,
            AccessRefusedException() to SyncFailure.REMOVED,
            IOException() to SyncFailure.NETWORK,
        )) {
            failure = error
            assertEquals(OnlineRestore.Failed(expected), runner.recover(me, "accès"))
        }
        failure = null
        phone.meta.set(MetaKey.SYNC_FOLDER, "content://dossier")
        assertNull(runner.recover(me, "accès"), "le dossier sert déjà")
        phone.meta.set(MetaKey.SYNC_FOLDER, null)
        assertFalse(runner.onFirebase().first())

        assertEquals(OnlineRestore.Back, runner.recover(me, "accès"))
        assertTrue(runner.onFirebase().first())
        assertNull(runner.recover(me, "accès"), "déjà relié")
        runner.useFolder()
        assertNull(runner.recover(me, "accès"), "déjà relié, même revenu au dossier")
    }

    @Test
    fun `erasing online first receives what is left, and leaves firebase only when done`() = runTest {
        twoMembers()
        runner.useFirebase("projet", "cle")
        runner.run()
        assertEquals(900_000_000, runner.onlineBytes().first())

        failure = IOException()
        assertEquals(SyncFailure.NETWORK, runner.eraseOnline())
        assertEquals(0, erased, "rien d'effacé sans avoir tout reçu")
        failure = NotebookClosingException()
        eraseFailure = QuotaReachedException()
        assertEquals(SyncFailure.QUOTA, runner.eraseOnline())
        assertTrue(runner.onFirebase().first())

        eraseFailure = null
        assertNull(runner.eraseOnline())
        assertEquals(1, erased)
        assertFalse(runner.onFirebase().first())
        assertNull(runner.onlineBytes().first())
        assertEquals(setOf("Chez Lu", "Le Bol"), phone.db.backupDao().restaurants().map { it.name }.toSet())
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
        assertEquals(SyncFailure.TOO_LARGE, reason(SnapshotTooLargeException()))
    }
}
