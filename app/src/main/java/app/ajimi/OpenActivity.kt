package app.ajimi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import app.ajimi.data.OpenInbox
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Le passage des notifications, des widgets et des raccourcis vers un écran précis (AJI-127). Sans rien afficher, il note
 * l'écran demandé puis ouvre [MainActivity]. Il n'est pas exporté : une autre appli ne peut ni faire naviguer Ajimi, ni
 * retirer ses notifications.
 */
class OpenActivity : Activity() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun openInbox(): OpenInbox
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OpenLink.read(intent)?.let {
            EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).openInbox().offer(it)
            OpenLink.dismissNotification(this, intent)
        }
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                // Les écrans déjà ouverts restent dessous, avec leur saisie.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}
