package app.ajimi.ui

import androidx.lifecycle.ViewModel
import app.ajimi.data.ShareInbox
import app.ajimi.domain.restaurant.SharedPlace
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class ShareViewModel @Inject constructor(inbox: ShareInbox) : ViewModel() {
    /** Un lien partagé en attente : l'appli ouvre alors une fiche préremplie. */
    val place: StateFlow<SharedPlace?> = inbox.place
}
