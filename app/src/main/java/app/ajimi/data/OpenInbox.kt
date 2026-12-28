package app.ajimi.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Un écran à ouvrir, demandé de l'extérieur de l'appli (une notification, un widget, un raccourci de l'icône). */
sealed interface OpenTarget {
    data object Tonight : OpenTarget
    data object Calendar : OpenTarget
    data object Achievements : OpenTarget
    data object Nearby : OpenTarget
    data object AddRestaurant : OpenTarget

    /** Une visite, dans un resto à choisir. */
    data object NewVisit : OpenTarget
    data class Restaurant(val id: String) : OpenTarget
    data class Outing(val id: String) : OpenTarget

    /** Le resto d'une sortie, ou la sortie elle-même s'il n'est pas choisi. */
    data class OutingPlace(val id: String) : OpenTarget

    /** La visite à écrire après une sortie (AJI-96). */
    data class OutingVisit(val id: String) : OpenTarget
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
