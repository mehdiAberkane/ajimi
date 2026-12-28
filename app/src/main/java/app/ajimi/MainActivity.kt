package app.ajimi

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.data.OpenInbox
import app.ajimi.data.ShareInbox
import app.ajimi.data.appearance.AppearanceStore
import app.ajimi.data.notify.LongTimeReminders
import app.ajimi.data.sync.SyncWorker
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.ui.AjimiAppRoot
import app.ajimi.ui.RootState
import app.ajimi.ui.RootViewModel
import app.ajimi.ui.backup.BackupViewModel
import app.ajimi.ui.backup.RestoreOutcome
import app.ajimi.ui.notebook.JoinDialog
import app.ajimi.ui.onboarding.OnboardingScreen
import app.ajimi.ui.theme.AjimiTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val root: RootViewModel by viewModels()

    /** Ici et pas dans l'accueil : celui-ci disparaît dès que la restauration a donné un carnet au téléphone. */
    private val backup: BackupViewModel by viewModels()

    @Inject lateinit var shareInbox: ShareInbox

    /** Rempli par [OpenActivity]. */
    @Inject lateinit var openInbox: OpenInbox

    @Inject lateinit var appearanceStore: AppearanceStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val appearance by appearanceStore.appearance.collectAsStateWithLifecycle()
            val dark = appearance.palette.isDark(appearance.mode, isSystemInDarkTheme())
            // Icônes de la barre d'état lisibles sur le fond choisi, même s'il n'est pas celui du téléphone.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) {
                        SystemBarStyle.dark(
                            Color.TRANSPARENT,
                        )
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (dark) {
                        SystemBarStyle.dark(
                            Color.TRANSPARENT,
                        )
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                )
                onDispose {}
            }
            AjimiTheme(appearance.palette, appearance.mode) {
                val state by root.state.collectAsStateWithLifecycle()
                val invitation by root.pendingInvitation.collectAsStateWithLifecycle()
                when (state) {
                    RootState.LOADING -> Unit
                    RootState.NEEDS_SETUP -> OnboardingScreen(invitation, root::consumeInvitation, backup)
                    RootState.READY -> {
                        AjimiAppRoot()
                        RestoreOutcome(backup)
                        invitation?.let { JoinDialog(it, onClose = root::consumeInvitation) }
                    }
                }
            }
        }
    }

    /** Synchro au lancement et à chaque retour au premier plan. */
    override fun onStart() {
        super.onStart()
        SyncWorker.schedule(this)
        LongTimeReminders.schedule(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // Rouverte depuis les récentes, l'app reçoit de nouveau le partage ou l'invitation d'avant (AJI-127).
        if (intent == null || OpenLink.isReplayed(intent)) return
        when (intent.action) {
            Intent.ACTION_VIEW -> handleInvitation(intent)
            Intent.ACTION_SEND -> handleShare(intent)
        }
    }

    /**
     * Un lien partagé depuis une autre appli (Maps, Instagram, navigateur…) : il devient une fiche
     * « à tester » préremplie, que l'utilisateur valide. Rien n'est téléchargé.
     * Sans carnet, le partage attend la fin de l'accueil.
     */
    private fun handleShare(intent: Intent) {
        if (intent.type?.startsWith("text/") != true) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        shareInbox.offer(SharedLink.parse(text, intent.getStringExtra(Intent.EXTRA_SUBJECT)))
    }

    /** Lien `ajimi://join?notebook=…` : ouvert depuis le QR code d'invitation. */
    private fun handleInvitation(intent: Intent?) {
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        root.onInvitationLink(link)
    }
}
