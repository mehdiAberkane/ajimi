package app.ajimi

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.data.sync.SyncWorker
import app.ajimi.ui.AjimiAppRoot
import app.ajimi.ui.RootState
import app.ajimi.ui.RootViewModel
import app.ajimi.ui.onboarding.OnboardingScreen
import app.ajimi.ui.theme.AjimiTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val root: RootViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleInvitation(intent)
        setContent {
            AjimiTheme {
                val state by root.state.collectAsStateWithLifecycle()
                val invitation by root.pendingInvitation.collectAsStateWithLifecycle()
                when (state) {
                    RootState.LOADING -> Unit
                    RootState.NEEDS_SETUP -> OnboardingScreen(invitation, root::consumeInvitation)
                    RootState.READY -> AjimiAppRoot()
                }
            }
        }
    }

    /** Synchro au lancement et à chaque retour au premier plan. */
    override fun onStart() {
        super.onStart()
        SyncWorker.schedule(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInvitation(intent)
    }

    /** Lien `ajimi://join?notebook=…` : ouvert depuis le QR code d'invitation. */
    private fun handleInvitation(intent: Intent?) {
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        if (root.state.value == RootState.READY) {
            Toast.makeText(this, R.string.onboarding_already_member, Toast.LENGTH_LONG).show()
        } else {
            root.onInvitationLink(link)
        }
    }
}
