package app.ajimi.ui

import androidx.lifecycle.ViewModel
import app.ajimi.data.OpenInbox
import app.ajimi.data.OpenTarget
import app.ajimi.data.OutingRepository
import app.ajimi.data.ShareInbox
import app.ajimi.domain.restaurant.SharedPlace
import app.ajimi.ui.navigation.openRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class ShareViewModel @Inject constructor(
    inbox: ShareInbox,
    private val openInbox: OpenInbox,
    private val outings: OutingRepository,
) : ViewModel() {
    /** Un lien partagé en attente : l'appli ouvre alors une fiche préremplie. */
    val place: StateFlow<SharedPlace?> = inbox.place

    /** Un écran demandé par une notification ou le widget « Ce soir ? ». */
    val openTarget: StateFlow<OpenTarget?> = openInbox.target
    fun consumeOpenTarget() = openInbox.consume()

    suspend fun routeFor(target: OpenTarget): Any {
        val outingId = when (target) {
            is OpenTarget.Outing -> target.id
            is OpenTarget.OutingPlace -> target.id
            else -> null
        }
        return openRoute(target, outingId?.let { outings.row(it) })
    }
}
