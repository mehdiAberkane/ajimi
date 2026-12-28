package app.ajimi.data.sync

import android.content.ContextWrapper
import android.net.Uri
import app.ajimi.data.NotebookSetup
import app.ajimi.data.TestNotebook
import app.ajimi.data.backup.BackupRestore
import app.ajimi.di.EmulatorFirebaseHttp
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.FirebaseInvitation
import app.ajimi.domain.notebook.Invitation
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.Sha256
import app.ajimi.sync.crypto.NotebookKey
import app.ajimi.sync.firebase.FirebaseHttp
import app.ajimi.sync.firebase.HttpReply
import app.ajimi.sync.folder.DirectoryFileStore
import app.ajimi.sync.folder.FolderSyncBackend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Un carnet passe du dossier à Firebase puis revient, avec les vraies règles d'accès. Sauté sans l'émulateur :
 * tools/firestore-emulator.sh ./gradlew :app:testDebugUnitTest --tests '*FirebaseSwitchTest'
 */
@RunWith(RobolectricTestRunner::class)
class FirebaseSwitchTest {
    private val host = System.getenv("FIRESTORE_EMULATOR_HOST").orEmpty()
    private val notebook = UuidV7.generate()
    private val shared = Files.createTempDirectory("ajimi-dossier").toFile()
    private val aki = Phone()
    private val basile = Phone()

    private inner class Phone(memberId: String = UuidV7.generate()) : AutoCloseable {
        val data = TestNotebook(notebook, memberId)
        val status = NotebookStatus.Configured(notebook, data.memberId)
        private val private = Files.createTempDirectory("ajimi-prive").toFile()
        private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getNoBackupFilesDir(): File = private
        }

        /** Comme après un redémarrage de l'app : tout est relu du téléphone. */
        fun link() = FirebaseLink(
            context,
            EmulatorFirebaseHttp("http://$host/").let { http ->
                FirebaseHttp { url, type, token, body ->
                    if (requestsLeft-- <= 0) throw IOException("coupure")
                    // Le projet d'un piégeur : une autre base du même émulateur.
                    val reply = http.post(url.toEmulator(), type, token, body.toEmulator())
                    HttpReply(reply.status, reply.body.replace(TRAP_ROOT_IN_EMULATOR, TRAP_ROOT), reply.date)
                }
            },
            ReversingBox(),
        )

        var requestsLeft = Int.MAX_VALUE

        suspend fun firebase() = link().transport(status) { data.db.photoDao().referencedHashes() + data.db.photoDao().removedHashes() }

        val runner = data.syncRunner(
            object : SyncTransports {
                override suspend fun current(notebook: NotebookStatus.Configured) = if (data.meta.observe(MetaKey.SYNC_TRANSPORT).first() ==
                    null
                ) {
                    SyncTransport(FolderSyncBackend(DirectoryFileStore(shared), notebook.notebookId), false, null)
                } else {
                    firebase()
                }

                override suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) =
                    link().found(projectId, apiKey, notebook)

                override suspend fun joinFirebase(notebookId: String, invitation: FirebaseInvitation, known: KnownEntries?) =
                    link().join(notebookId, invitation, known)
                override suspend fun isLinkedToFirebase(notebookId: String) = link().isLinked(notebookId)
                override suspend fun firebaseAccess(notebookId: String) = link().access(notebookId)
                override suspend fun recoverFirebase(notebook: NotebookStatus.Configured, access: String, known: KnownEntries?) =
                    link().recover(notebook, access, known)
                override suspend fun eraseFirebase(notebookId: String) = link().erase(notebookId)
            },
        )

        val setup = NotebookSetup(data.meta, data.session, runner)

        suspend fun invites(phone: Phone) = link().invite(notebook, phone.data.memberId, newMember = false)

        suspend fun put(type: EntityType, id: String, vararg fields: Pair<String, String>) =
            data.session.patch(type, id, fields.associate { it.first to JsonPrimitive(it.second) })

        suspend fun sync() = assertTrue(runner.run(), "${runner.status.value}").let { assertIs<SyncStatus.Done>(runner.status.value) }
        suspend fun useFirebase() = runner.useFirebase(EmulatorFirebaseHttp.PROJECT, EmulatorFirebaseHttp.API_KEY)
        suspend fun restaurants() = data.db.backupDao().restaurants().map { it.name }.toSet()
        override fun close() = data.close()
    }

    @Before
    fun emulator() = assumeTrue("Émulateur Firestore absent", host.isNotEmpty())

    @AfterTest
    fun close() {
        aki.close()
        basile.close()
    }

    /** Ce que le propriétaire fait dans la console. */
    private fun expectNotebook(database: String = "(default)") {
        val name = "projects/${EmulatorFirebaseHttp.PROJECT}/databases/$database/documents"
        val body = """{"writes":[{"update":{"name":"$name/openings/$notebook","fields":{}}}]}"""
        val request = HttpRequest.newBuilder(URI("http://$host/v1/$name:commit")).header("Authorization", "Bearer owner")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build()
        assertEquals(200, HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode())
    }

    private suspend fun fillOnFolder() {
        for ((phone, name) in listOf(aki to "Aki", basile to "Basile")) {
            phone.data.start()
            phone.put(EntityType.MEMBER, phone.data.memberId, "name" to name)
            phone.put(EntityType.RESTAURANT, "resto-$name", "name" to "Chez $name")
        }
        aki.sync()
        basile.sync()
        aki.sync()
        assertEquals(setOf("Chez Aki", "Chez Basile"), aki.restaurants())
    }

    @Test
    fun `from the folder to firebase and back, nothing is lost`() = runTest {
        fillOnFolder()
        val photo = "une photo".encodeToByteArray()
        val sha = Sha256.of(photo)
        aki.data.photos.write(sha, photo)
        aki.put(EntityType.VISIT, "v1", "restaurantId" to "resto-Aki")
        aki.put(EntityType.PHOTO, "p1", "visitId" to "v1", "sha256" to sha)

        assertEquals(SyncFailure.NOT_ALLOWED, aki.useFirebase())
        aki.sync()
        expectNotebook()
        assertNull(aki.useFirebase())
        val done = aki.sync()
        assertEquals(listOf("Basile"), done.absent)
        assertEquals(0, done.report.held)

        // Relu en entier depuis Firebase : tout ce qu'Aki connaît, entrées de Basile comprises.
        val online = aki.firebase().backend
        val known = aki.data.db.backupDao().journalAfter("", "", 100).map { it.id }.toSet()
        assertEquals(known, online.pull(null).envelopes.map { it.id }.toSet())
        assertContentEquals(photo, online.getPhoto(sha))

        // Chacun continue de son côté, puis Aki revient.
        aki.put(EntityType.RESTAURANT, "r3", "name" to "Vu sur Firebase")
        basile.put(EntityType.RESTAURANT, "r4", "name" to "Vu sur le dossier")
        aki.sync()
        basile.sync()
        assertEquals(setOf("Chez Aki", "Chez Basile", "Vu sur Firebase"), aki.restaurants())
        aki.runner.useFolder()
        aki.sync()
        basile.sync()
        val all = setOf("Chez Aki", "Chez Basile", "Vu sur Firebase", "Vu sur le dossier")
        assertEquals(all, aki.restaurants())
        assertEquals(all, basile.restaurants())

        // Et repart : le carnet en ligne est déjà le sien.
        assertTrue(aki.runner.backToFirebase())
        aki.sync()
    }

    @Test
    fun `after a restore, the other members' entries do not block the sync`() = runTest {
        fillOnFolder()
        val backup = File.createTempFile("sauvegarde", ".zip")
        aki.data.exporter.export(Uri.fromFile(backup), null)
        expectNotebook()
        assertNull(aki.useFirebase())
        aki.sync()
        // Basile entre après avoir restauré : les entrées d'Aki sont « à envoyer » chez lui, mais il n'en a pas le droit.
        basile.data.importer.restore(Uri.fromFile(backup), null) {}
        assertNull(basile.runner.join(aki.invites(basile)))
        val report = basile.sync().report
        assertEquals(0, report.held)
        assertEquals(2, report.pushed)
        backup.delete()
    }

    @Test
    fun `two members move from the folder to firebase, nothing is lost`() = runTest {
        fillOnFolder()
        basile.put(EntityType.RESTAURANT, "r5", "name" to "Pas encore synchronisé")
        expectNotebook()
        assertNull(aki.useFirebase())
        // Aki envoie aussi ce qu'il connaît de Basile, au cas où celui-ci n'aurait plus de téléphone.
        assertEquals(4, aki.sync().report.pushed)

        assertNull(basile.runner.join(aki.invites(basile)))
        assertEquals(emptyList(), basile.sync().absent)
        basile.put(EntityType.RESTAURANT, "resto-Aki", "note" to "Très bon")
        basile.sync()
        assertEquals(emptyList(), aki.sync().absent)
        val all = setOf("Chez Aki", "Chez Basile", "Pas encore synchronisé")
        assertEquals(all, aki.restaurants())
        assertEquals(all, basile.restaurants())
        assertEquals("Très bon", aki.data.db.entityDao().restaurant("resto-Aki")?.note)
    }

    @Test
    fun `a new person, then a member's new phone, get the whole notebook by scanning`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()

        val chloeId = UuidV7.generate()
        Phone(chloeId).use { chloe ->
            assertNull(chloe.setup.join(aki.link().invite(notebook, chloeId, newMember = true), " Chloé "))
            assertEquals(setOf("Chez Aki", "Chez Basile"), chloe.restaurants())
        }
        // Basile a réinstallé l'appli : même membre, et son nom n'est pas redemandé.
        Phone(basile.data.memberId).use { again ->
            assertNull(again.setup.join(aki.invites(basile), ""))
            assertEquals(setOf("Chez Aki", "Chez Basile"), again.restaurants())
            val names = again.data.db.memberDao().observeActive().first().associate { it.id to it.name }
            assertEquals(mapOf(aki.data.memberId to "Aki", basile.data.memberId to "Basile", chloeId to "Chloé"), names)
        }
    }

    @Test
    fun `a removed phone is told so, and comes back with a new invitation`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        assertNull(basile.runner.join(aki.invites(basile)))
        basile.sync()
        val devices = basile.link().devices(notebook)
        assertEquals(false, devices.owner)
        assertEquals(true, aki.link().devices(notebook).owner)

        aki.link().remove(notebook, devices.me)
        assertEquals(false, basile.runner.run())
        assertEquals(SyncStatus.Failed(SyncFailure.REMOVED), basile.runner.status.value)
        assertNull(basile.runner.join(aki.invites(basile)))
        basile.sync()
    }

    private suspend fun Phone.export(file: File) = data.exporter.export(Uri.fromFile(file), PHRASE)

    private suspend fun Phone.restore(file: File) =
        assertIs<BackupRestore.Done>(data.importer.restore(Uri.fromFile(file), PHRASE) {}).online

    @Test
    fun `every phone lost, a sealed backup is enough to get back what came after it`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        val backup = File.createTempFile("sauvegarde", ".ajimi")
        aki.export(backup)
        aki.put(EntityType.RESTAURANT, "r9", "name" to "Après la sauvegarde")
        aki.sync()

        Phone(aki.data.memberId).use { found ->
            assertEquals(OnlineRestore.Back, found.restore(backup))
            found.sync()
            assertEquals(setOf("Chez Aki", "Chez Basile", "Après la sauvegarde"), found.restaurants())

            // Il a son propre compte : retirer le téléphone perdu ne le coupe pas, mais ferme la vieille sauvegarde.
            val devices = found.link().devices(notebook)
            assertTrue(devices.owner)
            assertEquals(2, devices.devices.size)
            found.link().remove(notebook, devices.devices.single { it.uid != devices.me }.uid)
            found.sync()
            Phone(aki.data.memberId).use { thief ->
                assertEquals(OnlineRestore.Failed(SyncFailure.REMOVED), thief.restore(backup))
            }
            found.export(backup)
            Phone(aki.data.memberId).use { assertEquals(OnlineRestore.Back, it.restore(backup)) }
        }
        backup.delete()
    }

    @Test
    fun `the owner erases the notebook online, phones keep theirs, and it can start again`() = runTest {
        fillOnFolder()
        val photo = "une photo".encodeToByteArray()
        val sha = Sha256.of(photo)
        aki.data.photos.write(sha, photo)
        aki.put(EntityType.VISIT, "v1", "restaurantId" to "resto-Aki")
        aki.put(EntityType.PHOTO, "p1", "visitId" to "v1", "sha256" to sha)
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        assertNull(basile.runner.join(aki.invites(basile)))
        basile.put(EntityType.RESTAURANT, "r6", "name" to "Dernier ajout")
        basile.sync()
        assertEquals(SyncFailure.REMOVED, basile.runner.eraseOnline(), "pas le propriétaire")
        assertEquals(2, aki.link().devices(notebook).devices.size)

        assertNull(aki.runner.eraseOnline())
        val all = setOf("Chez Aki", "Chez Basile", "Dernier ajout")
        assertEquals(all, aki.restaurants(), "reçu avant d'effacer")
        assertEquals(false, aki.runner.onFirebase().first())
        assertEquals(false, aki.link().isLinked(notebook))
        assertNull(aki.link().access(notebook))
        assertEquals(false, basile.runner.run())
        assertEquals(SyncStatus.Failed(SyncFailure.REMOVED), basile.runner.status.value)
        assertEquals(all, basile.restaurants())

        assertEquals(SyncFailure.NOT_ALLOWED, aki.useFirebase(), "l'autorisation est partie avec")
        expectNotebook()
        assertNull(aki.useFirebase())
        assertEquals(0, aki.sync().report.held)
        assertContentEquals(photo, aki.firebase().backend.getPhoto(sha), "renvoyée aussi")
        val known = aki.data.db.backupDao().journalAfter("", "", 100).map { it.id }.toSet()
        assertEquals(known, aki.firebase().backend.pull(null).envelopes.map { it.id }.toSet())
    }

    @Test
    fun `an erasure cut short stops the sync until it is finished`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        // Fermé, puis la coupure.
        aki.requestsLeft = 3
        assertFailsWith<IOException> { aki.link().erase(notebook) }
        aki.requestsLeft = Int.MAX_VALUE
        assertTrue(aki.link().devices(notebook).closing)
        assertEquals(false, aki.runner.run())
        assertEquals(SyncStatus.Failed(SyncFailure.CLOSING), aki.runner.status.value)
        assertNull(aki.link().access(notebook))
        assertNull(aki.runner.eraseOnline())
        assertEquals(false, aki.runner.onFirebase().first())
    }

    @Test
    fun `an invitation with another key changes nothing`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        val good = aki.invites(basile)
        val forged = good.copy(firebase = good.firebase!!.copy(key = NotebookKey.generate().encode()))
        assertEquals(SyncFailure.WRONG_KEY, basile.runner.join(forged))
        assertEquals(false, basile.runner.onFirebase().first())
        assertEquals(false, basile.link().isLinked(notebook))

        assertNull(basile.runner.join(good), "la bonne clé marche encore sur ce téléphone")
        basile.sync()
    }

    @Test
    fun `a trapped link cannot change the key of a linked phone`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        val good = aki.invites(basile)
        assertNull(basile.runner.join(good))
        val trapped = good.copy(firebase = good.firebase!!.copy(key = NotebookKey.generate().encode()))
        assertEquals(SyncFailure.WRONG_KEY, basile.runner.join(trapped))
        basile.sync()
        aki.sync()
        assertEquals(0, aki.sync().report.rejected)
    }

    @Test
    fun `a trapped link to another project sends nothing, and never moves a linked phone`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        // Quelqu'un qui connaît l'identifiant du carnet monte le sien, sur son projet, avec sa clé.
        val eve = Phone()
        expectNotebook(TRAP_DATABASE)
        eve.link().found(TRAP, TRAP_KEY, eve.status)
        val trap = Invitation(notebook, eve.link().invite(notebook, basile.data.memberId, newMember = false).firebase!!)
        assertEquals(TRAP, trap.firebase!!.projectId)

        assertEquals(SyncFailure.UNPROVEN, basile.runner.join(trap), "journal vide : rien de connu")
        assertEquals(false, basile.runner.onFirebase().first())
        assertEquals(false, basile.link().isLinked(notebook))
        val stolen = eve.link().transport(eve.status) { emptyList() }.backend
        assertEquals(emptyList(), stolen.pull(null).envelopes, "rien n'est parti chez lui")

        // Même avec la vraie clé, qu'un ancien membre a gardée : un téléphone relié ne change pas de projet.
        assertNull(basile.runner.join(aki.invites(basile)))
        basile.sync()
        val withKey = Invitation(
            notebook,
            eve.link().invite(notebook, basile.data.memberId, newMember = false).firebase!!.copy(key = aki.invites(basile).firebase!!.key),
        )
        assertEquals(SyncFailure.OTHER_PROJECT, basile.runner.join(withKey))
        assertEquals(SyncFailure.OTHER_PROJECT, basile.runner.join(trap))
        basile.sync()
        assertEquals(emptyList(), stolen.pull(null).envelopes)
        eve.close()
    }

    @Test
    fun `a phone with entries joins only where it finds one of them, unchanged`() = runTest {
        fillOnFolder()
        expectNotebook()
        aki.useFirebase()
        aki.sync()
        assertNull(basile.runner.join(aki.invites(basile)), "l'histoire commune est en ligne")
        basile.sync()
        assertEquals(setOf("Chez Aki", "Chez Basile"), basile.restaurants())

        // Un téléphone neuf n'a rien à prouver, et rien à perdre.
        Phone(basile.data.memberId).use { fresh ->
            assertNull(fresh.runner.join(aki.invites(fresh)))
            fresh.sync()
            assertEquals(setOf("Chez Aki", "Chez Basile"), fresh.restaurants())
        }
    }

    private fun String.toEmulator() =
        replace(TRAP_ROOT, TRAP_ROOT_IN_EMULATOR).replace("?key=$TRAP_KEY", "?key=${EmulatorFirebaseHttp.API_KEY}")

    private companion object {
        const val PHRASE = "tomate cheval orage"
        const val TRAP = "demo-piege"
        const val TRAP_KEY = "demo-piege-cle-de-test"
        const val TRAP_DATABASE = "piege"
        const val TRAP_ROOT = "projects/$TRAP/databases/(default)"
        const val TRAP_ROOT_IN_EMULATOR = "projects/${EmulatorFirebaseHttp.PROJECT}/databases/$TRAP_DATABASE"
    }
}
