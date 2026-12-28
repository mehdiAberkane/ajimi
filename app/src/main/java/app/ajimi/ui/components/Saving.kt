package app.ajimi.ui.components

import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.DeletedMeanwhileException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Pourquoi un formulaire n'a pas été enregistré. */
enum class SaveFailure(val message: Int) {
    ERROR(R.string.save_failed),

    /** Supprimé entre-temps, d'ici ou d'un autre téléphone (AJI-128). */
    DELETED(R.string.save_deleted),
}

/**
 * Enregistre un formulaire : un échec (carnet, base pleine…) appelle [onFailed] au lieu d'arrêter l'app (AJI-111).
 * Le formulaire reste occupé après un succès : l'écran se ferme, et un second appui n'enregistre pas une deuxième fois (AJI-130).
 */
internal fun ViewModel.launchSave(onFailed: (SaveFailure) -> Unit, save: suspend () -> Unit) {
    viewModelScope.launch {
        try {
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Le type seul : le message pourrait contenir un bout du carnet.
            Log.w("Ajimi", "Enregistrement impossible : ${e.javaClass.simpleName}")
            onFailed(if (e is DeletedMeanwhileException) SaveFailure.DELETED else SaveFailure.ERROR)
        }
    }
}

/** À côté du bouton « Enregistrer », quand l'enregistrement a échoué. */
@Composable
internal fun SaveFailed(failure: SaveFailure?) {
    if (failure != null) Text(stringResource(failure.message), color = MaterialTheme.colorScheme.error)
}
