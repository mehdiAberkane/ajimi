package app.ajimi.data.sync

import android.content.ContextWrapper
import app.ajimi.data.places.SecretBox
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.firebase.AccountLostException
import app.ajimi.sync.firebase.FirebaseHttp
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Robolectric n'a pas l'Android Keystore : ce chiffrement-ci suffit pour voir ce qui est écrit. */
class ReversingBox(var working: Boolean = true, var lost: Boolean = false) : SecretBox {
    override fun seal(plain: String): String {
        check(working) { "Keystore en panne" }
        return plain.reversed()
    }

    override fun open(sealed: String): String? = sealed.reversed().takeUnless { lost }
}

/** AJI-121 : la clé du carnet et le compte ne sont plus en clair dans le stockage de l'app. */
@RunWith(RobolectricTestRunner::class)
class SealedTextStoreTest {
    private val private = Files.createTempDirectory("ajimi-prive").toFile()
    private val file = File(private, "firebase/key-test")
    private val box = ReversingBox()
    private val store = SealedTextStore(FileTextStore(file), box)

    private fun writeClear(text: String, to: File = file) {
        to.parentFile!!.mkdirs()
        to.writeText(text)
    }

    @Test
    fun `a secret is never written as it is`() = runTest {
        assertNull(store.load())
        store.save("cle-du-carnet")
        assertFalse("cle-du-carnet" in file.readText())
        assertEquals("cle-du-carnet", SealedTextStore(FileTextStore(file), box).load())
        store.save("")
        assertEquals("", store.load())
        assertFalse(store.isLost())
    }

    @Test
    fun `a clear file from before is sealed when first read, and stays usable if it cannot be`() = runTest {
        writeClear("cle-du-carnet")
        box.working = false
        assertEquals("cle-du-carnet", store.load())
        assertEquals("cle-du-carnet", file.readText(), "rien n'est perdu")
        assertFailsWith<IOException> { store.save("autre") }

        box.working = true
        assertEquals("cle-du-carnet", store.load())
        assertFalse("cle-du-carnet" in file.readText())
        assertEquals("cle-du-carnet", store.load())
    }

    @Test
    fun `a phone whose key no longer opens never makes another one`() = runTest {
        val notebook = UuidV7.generate()
        store.save("cle-du-carnet")
        file.copyTo(File(private, "firebase/key-$notebook"))
        box.lost = true
        assertTrue(store.isLost())

        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getNoBackupFilesDir(): File = private
        }
        val link = FirebaseLink(context, FirebaseHttp { _, _, _, _ -> error("aucune demande ne doit partir") }, box)
        assertFalse(link.isLinked(notebook))
        assertFailsWith<AccountLostException> {
            link.found("projet-de-test", "cle-de-test-0123456789", NotebookStatus.Configured(notebook, UuidV7.generate()))
        }
    }
}
