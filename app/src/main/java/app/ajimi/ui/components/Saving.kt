package app.ajimi.ui.components

import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Enregistre un formulaire : un échec (carnet, base pleine…) appelle [onFailed] au lieu d'arrêter l'app (AJI-111).
 * Le formulaire reste occupé après un succès : l'écran se ferme, et un second appui n'enregistre pas une deuxième fois (AJI-130).
 */
internal fun ViewModel.launchSave(onFailed: () -> Unit, save: suspend () -> Unit) {
    viewModelScope.launch {
        try {
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Le type seul : le message pourrait contenir un bout du carnet.
            Log.w("Ajimi", "Enregistrement impossible : ${e.javaClass.simpleName}")
            onFailed()
        }
    }
}

/** À côté du bouton « Enregistrer », quand l'enregistrement a échoué. */
@Composable
internal fun SaveFailed(failed: Boolean) {
    if (failed) Text(stringResource(R.string.save_failed), color = MaterialTheme.colorScheme.error)
}
