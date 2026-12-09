package app.ajimi.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Un écran à ouvrir, demandé de l'extérieur de l'appli (le widget « Ce soir ? »). */
sealed interface OpenTarget {
    data object Tonight : OpenTarget
    data class Restaurant(val id: String) : OpenTarget
}

/** La dernière demande d'ouverture, en attente que la navigation la prenne. */
@Singleton
class OpenInbox @Inject constructor() {
    private val pending = MutableStateFlow<OpenTarget?>(null)
    val target: StateFlow<OpenTarget?> = pending.asStateFlow()

    fun offer(target: OpenTarget) {
        pending.value = target
    }

    fun consume() {
        pending.value = null
    }
}
