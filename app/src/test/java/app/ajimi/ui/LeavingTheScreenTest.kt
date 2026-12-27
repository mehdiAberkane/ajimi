package app.ajimi.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.data.backup.BackupRestore
import app.ajimi.data.takeout.TakeoutFiles
import app.ajimi.data.takeout.TakeoutImporter
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.ui.backup.BackupRuns
import app.ajimi.ui.backup.BackupState
import app.ajimi.ui.backup.BackupViewModel
import app.ajimi.ui.takeout.TakeoutImportState
import app.ajimi.ui.takeout.TakeoutImportViewModel
import app.ajimi.ui.takeout.TakeoutImports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Quitter l'écran ne coupe ni un import, ni un export, ni une restauration (AJI-132). Données inventées. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LeavingTheScreenTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val importer = TakeoutImporter(restaurants, visits, phone.session)

    /** Le travail ne commence que quand le test se met en attente : l'écran est donc toujours vu avant la fin. */
    private val scheduler = TestCoroutineScheduler()
    private val imports = TakeoutImports(importer, StandardTestDispatcher(scheduler))
    private val runs = BackupRuns(phone.exporter, phone.importer, StandardTestDispatcher(scheduler))
    private val folder = Files.createTempDirectory("ajimi-ecran").toFile()

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
        folder.deleteRecursively()
    }

    /** Un écran ouvert : le quitter détruit son ViewModel, comme un retour arrière. */
    private class Screen<T : ViewModel>(type: Class<T>, create: () -> T) {
        private val store = ViewModelStore()
        val model: T = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                override fun <V : ViewModel> create(modelClass: Class<V>): V = modelClass.cast(create())!!
            },
        )[type]

        fun leave() = store.clear()
    }

    private fun takeout() = Screen(TakeoutImportViewModel::class.java) { TakeoutImportViewModel(TakeoutFiles(context), importer, imports) }

    private fun backup() = Screen(BackupViewModel::class.java) { BackupViewModel(runs) }

    @Test
    fun `an import goes on without its screen, which shows it again`() = runTest {
        phone.start()
        val list = folder.resolve("À tester.csv")
        list.writeText(
            "Titre,Note,URL,Tags,Commentaire\n" + (1..230).joinToString("") {
                "Lieu $it,,https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x1:0x${it.toString(16)},,\n"
            },
        )
        val first = takeout()
        first.model.onFilesChosen(listOf(Uri.fromFile(list)))
        first.model.state.filterIsInstance<TakeoutImportState.Choose>().first()
        first.model.import()
        first.leave()

        val back = takeout()
        assertEquals(230, assertIs<TakeoutImportState.Importing>(back.model.state.value).total)
        assertEquals(230, back.model.state.filterIsInstance<TakeoutImportState.Done>().first().plan.toCreate.size)
        assertEquals(230, restaurants.observeLists().first().toTry.size)

        // Le résultat a été vu : l'écran repart de zéro.
        back.leave()
        assertIs<TakeoutImportState.Pick>(takeout().model.state.value)
    }

    @Test
    fun `an export then a restore go on without their screen`() = runTest {
        phone.start()
        restaurants.save(null, RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", ""))
        val file = Uri.fromFile(folder.resolve("sauvegarde.zip"))

        val exporting = backup()
        exporting.model.export(file, encrypted = false)
        exporting.leave()
        val exported = backup()
        assertEquals(BackupState.Exporting, exported.model.state.value)
        assertEquals(1, exported.model.state.filterIsInstance<BackupState.Exported>().first().export.restaurants)
        exported.leave()

        val restoring = backup()
        assertEquals(BackupState.Idle, restoring.model.state.value)
        restoring.model.restore(file)
        restoring.leave()
        val restored = backup()
        assertIs<BackupState.Restoring>(restored.model.state.value)
        assertIs<BackupRestore.Done>(restored.model.state.filterIsInstance<BackupState.Restored>().first().result)
    }

    @Test
    fun `the passphrase is forgotten once the export succeeded`() = runTest {
        phone.start()
        val screen = backup()
        screen.model.passphrase = "tomate cheval orage"
        screen.model.repeated = "tomate cheval orage"
        screen.model.export(Uri.fromFile(folder.resolve("sauvegarde.ajimi")), encrypted = true)
        screen.model.state.filterIsInstance<BackupState.Exported>().first()
        assertEquals("" to "", screen.model.passphrase to screen.model.repeated)
    }
}
