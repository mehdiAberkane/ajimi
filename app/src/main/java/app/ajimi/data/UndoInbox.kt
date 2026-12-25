package app.ajimi.data

import androidx.annotation.StringRes
import app.ajimi.R
import app.ajimi.domain.journal.EntityType
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Ce qu'on vient de faire ([message]), et de quoi revenir en arrière. */
class Undo(@param:StringRes val message: Int, val run: suspend () -> Unit)

/**
 * Le dernier geste qu'on peut annuler (AJI-155). Gardé hors des écrans : une fiche supprimée ferme le sien, et c'est
 * l'écran racine qui montre « Annuler ». Un seul à la fois ; les plus anciens restent dans la corbeille.
 */
@Singleton
class UndoInbox @Inject constructor(private val trash: TrashRepository) {
    private val mutable = MutableStateFlow<Undo?>(null)
    val pending: StateFlow<Undo?> = mutable.asStateFlow()

    /**
     * Supprime, puis propose « Annuler ». D'un seul tenant : l'écran d'une fiche supprimée se ferme, et annule ce qu'il
     * faisait encore. Sans cela, « Annuler » se perdait quand il se fermait assez vite.
     */
    suspend fun deleting(type: EntityType, id: String, delete: suspend () -> Unit) = withContext(NonCancellable) {
        delete()
        offer(messageOf(type)) { trash.restore(type, id) }
    }

    /** Change une note, puis propose « Annuler » ; [restore] remet la précédente. */
    suspend fun rating(removed: Boolean, restore: suspend () -> Unit, rate: suspend () -> Unit) = withContext(NonCancellable) {
        rate()
        offer(if (removed) R.string.undo_rating_removed else R.string.undo_rating_changed, restore)
    }

    private fun offer(@StringRes message: Int, run: suspend () -> Unit) {
        mutable.value = Undo(message, run)
    }

    /** Le message de [undo] a été vu : on n'efface pas un plus récent. */
    fun done(undo: Undo) {
        mutable.compareAndSet(undo, null)
    }

    @StringRes
    private fun messageOf(type: EntityType): Int = when (type) {
        EntityType.RESTAURANT -> R.string.undo_restaurant
        EntityType.VISIT -> R.string.undo_visit
        EntityType.DISH -> R.string.undo_dish
        EntityType.PHOTO -> R.string.undo_photo
        EntityType.DISH_WISH -> R.string.undo_wish
        EntityType.OUTING -> R.string.undo_outing
        EntityType.PERSON -> R.string.undo_person
        EntityType.THEME_LIST -> R.string.undo_list
        else -> error("Pas dans la corbeille : $type")
    }
}
