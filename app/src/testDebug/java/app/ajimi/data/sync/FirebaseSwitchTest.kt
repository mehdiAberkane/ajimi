package app.ajimi.data.sync

import android.content.ContextWrapper
import android.net.Uri
import app.ajimi.data.TestNotebook
import app.ajimi.di.EmulatorFirebaseHttp
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.Sha256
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
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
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

    private inner class Phone : AutoCloseable {
        val data = TestNotebook(notebook, UuidV7.generate())
        val status = NotebookStatus.Configured(notebook, data.memberId)
        private val private = Files.createTempDirectory("ajimi-prive").toFile()
        private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getNoBackupFilesDir(): File = private
        }

        /** Comme après un redémarrage de l'app : tout est relu du téléphone. */
        fun link() = FirebaseLink(context, EmulatorFirebaseHttp("http://$host/"))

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
            },
        )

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
    private fun expectNotebook() {
        val name = "projects/${EmulatorFirebaseHttp.PROJECT}/databases/(default)/documents"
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

        // Relu en entier depuis Firebase : tout ce qu'Aki a écrit, et rien que cela.
        val online = aki.firebase().backend
        val mine = aki.data.db.backupDao().journalAfter("", "", 100).filter { it.authorId == aki.data.memberId }.map { it.id }.toSet()
        assertEquals(mine, online.pull(null).envelopes.map { it.id }.toSet())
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
        assertNull(aki.useFirebase())
        aki.sync()
    }

    @Test
    fun `after a restore, the other member's entries do not block the sync`() = runTest {
        fillOnFolder()
        val backup = File.createTempFile("sauvegarde", ".zip")
        aki.data.exporter.export(Uri.fromFile(backup), null)
        expectNotebook()
        val fresh = Phone()
        fresh.data.meta.set(MetaKey.NOTEBOOK_ID, notebook)
        fresh.data.meta.set(MetaKey.MEMBER_ID, aki.data.memberId)
        fresh.use {
            it.data.importer.restore(Uri.fromFile(backup), null) {}
            assertNull(it.useFirebase())
            assertEquals(2, it.data.db.journalDao().pending(10).count { e -> e.authorId == basile.data.memberId })
            val report = it.sync().report
            assertEquals(2, report.pushed)
            assertEquals(0, report.held)
        }
        backup.delete()
    }
}
