package app.ajimi.ui.journey

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.ajimi.AjimiApplication
import app.ajimi.MainActivity
import app.ajimi.OpenLink
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.Invitation
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Les parcours clés, dans l'appli entière (AJI-77) : vraie activité, vraie injection, vraie base.
 * Données inventées uniquement.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = AjimiApplication::class)
class KeyJourneysTest {
    // La règle « v2 » : l'écran n'est redessiné que par le fil du test. L'ancienne le faisait sur le fil de fond d'où venait la
    // donnée, et le parcours échouait parfois (CalledFromWrongThreadException).
    val compose = createAndroidComposeRule<MainActivity>()

    /** Les tâches de fond (synchro, rappels) que l'activité planifie à son démarrage : en mémoire, sans attente. */
    private val workManager = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                WorkManagerTestInitHelper.initializeTestWorkManager(
                    ApplicationProvider.getApplicationContext(),
                    Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
                )
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(workManager).around(compose)

    @Test
    fun createNotebookAddRestaurantAndVisitThenFindItInItsList() {
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()

            waitUntilShown("Restaurants")
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            onNodeWithText("Nom").performTextInput("Le Bistrot Inventé")
            onNodeWithText("Enregistrer").performClick()

            waitUntilShown("Ajouter une visite")
            onNodeWithText("Ajouter une visite").performScrollTo().performClick()
            waitUntilShown("Ta note")
            onAllNodesWithText("8").onFirst().performScrollTo().performClick()
            onNodeWithText("Enregistrer").performClick()

            // De retour sur la fiche, restée défilée jusqu'aux visites : le nom du resto est plus haut, hors de l'écran.
            waitUntilShown("Ajouter une visite")
            activity.onBackPressedDispatcher.onBackPressed()
            waitUntilShown("Restaurants")
            // Tout le carnet, puis les deux filtres (AJI-169) : avec une visite, le resto a quitté « À tester » pour « Testés ».
            waitUntilShown("Le Bistrot Inventé")
            onNodeWithText("À tester").performClick()
            waitUntilGone("Le Bistrot Inventé")
            onNodeWithText("Testés").performClick()
            waitUntilShown("Le Bistrot Inventé")
            // Le filtre reste quand on revient d'un autre onglet.
            onNodeWithText("Agenda").performClick()
            waitUntilShown("Aujourd'hui")
            onNodeWithText("Restaurants").performClick()
            waitUntilShown("Testés")
            onNodeWithText("Testés").assertIsSelected()
            onNodeWithText("Testés").performClick()
            waitUntil(TIMEOUT_MS) { runCatching { onNodeWithText("Testés").assertIsNotSelected() }.isSuccess }
            waitUntilShown("Le Bistrot Inventé")
        }
    }

    /** AJI-174 : le crayon reste en haut de la fiche, et seulement là. */
    @Test
    fun thePencilStaysAtTheTopOfAPlaceAndOpensItsForm() {
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()
            waitUntilShown("Restaurants")
            onNodeWithContentDescription(PENCIL).assertDoesNotExist()
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            onNodeWithContentDescription(PENCIL).assertDoesNotExist()
            onNodeWithText("Nom").performTextInput("Le Bistrot Inventé")
            onNodeWithText("Enregistrer").performClick()

            waitUntilShown("Le Bistrot Inventé")
            waitUntil(TIMEOUT_MS) { runCatching { onNodeWithContentDescription(PENCIL).assertIsDisplayed() }.isSuccess }
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DELETE))
            onNodeWithText(DELETE).assertIsDisplayed()
            onNodeWithContentDescription(
                PENCIL,
            ).assertIsDisplayed().assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()

            waitUntilShown("Enregistrer")
            onNodeWithContentDescription(PENCIL).assertDoesNotExist()
            onNodeWithText("Nom").performTextReplacement("Le Bistrot Renommé")
            onNodeWithText("Enregistrer").performClick()
            waitUntil(TIMEOUT_MS) { runCatching { onNodeWithContentDescription(PENCIL).assertIsDisplayed() }.isSuccess }
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Le Bistrot Renommé"))
            onNodeWithText("Le Bistrot Renommé").assertIsDisplayed()
        }
    }

    /** AJI-158 : appui long sur l'icône, « Nouvelle visite ». */
    @Test
    fun theNewVisitShortcutAsksForThePlaceThenOpensTheVisit() {
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()
            waitUntilShown("Restaurants")
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            onNodeWithText("Nom").performTextInput("Le Bistrot Inventé")
            onNodeWithText("Enregistrer").performClick()
            waitUntilShown("Ajouter une visite")

            waitUntil(10_000) { ShortcutManagerCompat.getDynamicShortcuts(activity).any { it.shortLabel == "Le Bistrot Inventé" } }
            val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(activity).sortedBy { it.rank }
            assertEquals(
                listOf("Nouvelle visite", "Ce soir ?", "Autour de moi", "Ajouter un resto", "Le Bistrot Inventé"),
                shortcuts.map { it.shortLabel },
            )
            activity.openInbox.offer(OpenLink.read(shortcuts.first().intent)!!)
            waitUntilShown("Dernier resto ouvert")
            onNodeWithText("Dernier resto ouvert").performClick()
            waitUntilShown("Ta note")
        }
    }

    /** AJI-166 : l'agenda se feuillette au doigt, et « Aujourd'hui » y ramène. */
    @Test
    fun swipingTheCalendarChangesTheMonth() {
        fun title(month: YearMonth): String {
            val locale = compose.activity.resources.configuration.locales[0]
            return month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).replaceFirstChar { it.titlecase(locale) }
        }
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()
            waitUntilShown("Restaurants")
            onNodeWithText("Agenda").performClick()
            val now = YearMonth.now()
            waitUntilShown(title(now))
            onNodeWithText("Aujourd'hui").assertIsNotEnabled()
            onNodeWithText("15").performTouchInput { swipeLeft(startX = 0f, endX = -400f) }
            waitUntilShown(title(now.plusMonths(1)))
            waitForIdle()
            onNodeWithText("15").performTouchInput { swipeRight(startX = 0f, endX = 400f) }
            waitUntilShown(title(now))
            waitForIdle()
            onNodeWithText("15").performTouchInput { swipeRight(startX = 0f, endX = 400f) }
            waitUntilShown(title(now.minusMonths(1)))
            waitForIdle()
            onNodeWithText("Aujourd'hui").performScrollTo().performClick()
            waitUntilShown(title(now))
        }
    }

    @Test
    fun aRestaurantNeedsAName() {
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()

            waitUntilShown("Restaurants")
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            // En bas de la fiche, « Enregistrer » est toujours là, et ramène au nom, remonté à l'écran (AJI-166).
            onNodeWithText("Note libre").performScrollTo().performClick()
            onNodeWithText("Nom").assertIsNotDisplayed()
            onNodeWithText("Enregistrer").assertIsDisplayed().performClick()
            waitUntilShown(NAME_REQUIRED)
            waitForIdle()
            onNodeWithText("Nom").assertIsDisplayed().assertIsFocused()
            // Toujours sur le formulaire : rien n'a été ajouté.
            onNodeWithText("Nom").performTextInput("Chez Personne")
            onNodeWithText("Enregistrer").performClick()
            waitUntilShown("Ajouter une visite")
        }
    }

    @Test
    fun deletingARestaurantReturnsToTheList() {
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()
            waitUntilShown("Restaurants")
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            onNodeWithText("Nom").performTextInput("Chez Personne")
            onNodeWithText("Enregistrer").performClick()
            waitUntilShown("Ajouter une visite")

            onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DELETE))
            onNodeWithText(DELETE).performClick()
            waitUntilShown("Annuler")
            onAllNodesWithText("Supprimer").onLast().performClick()
            waitUntilGone("Ajouter une visite")
            waitUntilShown("Restaurants")
            waitForIdle()
            onNodeWithContentDescription("Ajouter un resto").assertExists()
            onNodeWithText("Chez Personne").assertDoesNotExist()

            // « Annuler », en bas de la liste, la ramène tout de suite (AJI-155).
            waitUntilShown("Resto supprimé")
            onNodeWithText("Annuler").performClick()
            waitUntilShown("Chez Personne")
            waitUntilGone("Resto supprimé")

            // Supprimée à nouveau, elle attend dans la corbeille.
            onNodeWithText("Chez Personne").performClick()
            waitUntilShown("Ajouter une visite")
            onNode(hasScrollToNodeAction()).performScrollToNode(hasText(DELETE))
            onNodeWithText(DELETE).performClick()
            waitUntilShown("Supprimer ce resto ?")
            onAllNodesWithText("Supprimer").onLast().performClick()
            waitUntilShown("Restaurants")
            waitUntilShown("Resto supprimé")
            waitForIdle()
            // La croix du message, nommée par Compose (en anglais sous Robolectric).
            onNodeWithContentDescription("Fermer", substring = true).performClick()
            waitUntilGone("Resto supprimé")
            onNodeWithContentDescription("Réglages").performClick()
            waitUntilShown("Corbeille")
            onNodeWithText("Corbeille").performScrollTo().performClick()
            waitUntilShown("Restos")
            onNodeWithContentDescription("Restaurer Chez Personne").performClick()
            waitUntilGone("Chez Personne")
            waitForIdle()
            onNodeWithContentDescription("Retour").performClick()
            waitUntilShown("Fiches en double")
            waitForIdle()
            onNodeWithContentDescription("Retour").performClick()
            waitUntilShown("Chez Personne")
        }
    }

    @Test
    fun leavingAFilledFormAsksFirst() {
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()
            waitUntilShown("Restaurants")
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            onNodeWithText("Nom").performTextInput("Chez Personne")

            // Le retour du téléphone, puis la flèche : la même question.
            waitForIdle()
            activity.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
            waitUntilShown(LEAVE)
            onNodeWithText("Continuer la saisie").performClick()
            waitUntilGone(LEAVE)
            onNodeWithText("Chez Personne").assertExists()
            onNodeWithContentDescription("Retour").performClick()
            waitUntilShown(LEAVE)
            onNodeWithText("Abandonner").performClick()
            waitUntilGone("Chez Personne")

            // Rien de saisi : on repart sans question.
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            onNodeWithContentDescription("Retour").performClick()
            waitUntilGone("Nom")
            onNodeWithText(LEAVE).assertDoesNotExist()
        }
    }

    /** Android 10, le plus ancien géré (AJI-151). */
    @Test
    @Config(sdk = [29])
    fun theOldestAndroidOpensTheNotebookAndAddsARestaurant() {
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()
            waitUntilShown("Restaurants")
            onNodeWithContentDescription("Ajouter un resto").performClick()
            waitUntilShown("Nom")
            onNodeWithText("Nom").performTextInput("Chez Personne")
            onNodeWithText("Enregistrer").performClick()
            waitUntilShown("Ajouter une visite")
        }
    }

    /** L'invitation d'un dossier partagé : un mauvais code est refusé, le bon ouvre ce carnet-là. */
    @Test
    fun joiningWithAnInvitationOpensThatNotebook() {
        val invitation = Invitation(UuidV7.generate()).link()
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Rejoindre").performClick()
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Code d'invitation").performScrollTo().performTextInput("pas un code")
            onNodeWithText("Rejoindre le carnet").performScrollTo().performClick()
            waitUntilShown("Ce code n'est pas une invitation Ajimi.")
            onNodeWithText("Code d'invitation").performTextReplacement(invitation)
            onNodeWithText("Rejoindre le carnet").performScrollTo().performClick()
            waitUntilShown("Restaurants")
            // Son invitation, à son tour, porte le même carnet.
            onNodeWithContentDescription("Réglages").performClick()
            waitUntilShown("Camille")
            onNodeWithText("Inviter quelqu'un").performScrollTo().performClick()
            waitUntilShown("Envoyer le code")
            onNodeWithText("Envoyer le code").performClick()
            waitForIdle()
            val chooser = shadowOf(activity).nextStartedActivity
            val shared = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
            assertTrue(invitation in shared?.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        }
    }

    /** Une sauvegarde en clair, puis sa restauration, par les vrais boutons. */
    @Test
    fun aBackupIsWrittenThenRestored() {
        val folder = Files.createTempDirectory("ajimi-parcours").toFile()
        val file = Uri.fromFile(folder.resolve("sauvegarde.zip"))
        with(compose) {
            waitUntilShown("Bienvenue dans Ajimi")
            onNodeWithText("Ton prénom").performTextInput("Camille")
            onNodeWithText("Créer le carnet").performClick()
            waitUntilShown("Restaurants")
            onNodeWithContentDescription("Réglages").performClick()
            waitUntilShown("Sauvegarde")
            onNodeWithText("Sauvegarde").performScrollTo().performClick()
            waitUntilShown("Exporter le carnet")
            onNodeWithText("Protéger par une phrase de passe").performScrollTo().performClick()
            onNodeWithText("Exporter le carnet").performScrollTo().performClick()
            chooseFile(Intent.ACTION_CREATE_DOCUMENT, file)
            waitUntilShown("Sauvegarde enregistrée.", part = true)

            onNodeWithText("Choisir une sauvegarde").performScrollTo().performClick()
            chooseFile(Intent.ACTION_OPEN_DOCUMENT, file)
            waitUntilShown("Sauvegarde restaurée.", part = true)
        }
        folder.deleteRecursively()
    }

    /** Répond à la place du sélecteur de fichiers d'Android. */
    private fun chooseFile(action: String, file: Uri) {
        compose.waitForIdle()
        val activity = shadowOf(compose.activity)
        val asked = activity.nextStartedActivityForResult
        assertEquals(action, asked.intent.action)
        compose.activity.runOnUiThread { activity.receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(file)) }
    }

    private fun waitUntilShown(text: String, part: Boolean = false) {
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(text, substring = part).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitUntilGone(text: String) {
        compose.waitUntil(TIMEOUT_MS) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val PENCIL = "Modifier la fiche"
        const val DELETE = "Supprimer la fiche"
        const val LEAVE = "Abandonner les modifications ?"
        const val NAME_REQUIRED = "Le nom est obligatoire."
    }
}
