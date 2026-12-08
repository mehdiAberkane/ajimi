package app.ajimi.data

import app.ajimi.domain.restaurant.SharedPlace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Le dernier lien partagé vers Ajimi, en attente d'être ouvert en fiche « à tester ». */
@Singleton
class ShareInbox @Inject constructor() {
    private val pending = MutableStateFlow<SharedPlace?>(null)
    val place: StateFlow<SharedPlace?> = pending.asStateFlow()

    fun offer(place: SharedPlace) {
        pending.value = place
    }

    fun consume(): SharedPlace? = pending.value.also { pending.value = null }
}
