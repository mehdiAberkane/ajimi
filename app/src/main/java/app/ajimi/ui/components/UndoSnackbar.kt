package app.ajimi.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.Undo
import app.ajimi.data.UndoInbox
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UndoViewModel @Inject constructor(private val inbox: UndoInbox) : ViewModel() {
    val pending: StateFlow<Undo?> = inbox.pending

    fun undo(undo: Undo) {
        inbox.done(undo)
        viewModelScope.launch { undo.run() }
    }

    fun done(undo: Undo) = inbox.done(undo)
}

/** « Annuler », quelques secondes en bas d'écran, après une suppression ou un changement de note (AJI-155). */
@Composable
fun UndoSnackbar(viewModel: UndoViewModel = hiltViewModel()) {
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val host = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(pending) {
        val undo = pending ?: return@LaunchedEffect
        val result = host.showSnackbar(
            message = resources.getString(undo.message),
            actionLabel = resources.getString(R.string.cancel),
            // Il couvre le bas de l'écran : on peut le fermer sans attendre.
            withDismissAction = true,
            // Une durée courte ; Android l'allonge pour qui se sert d'un lecteur d'écran.
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undo(undo) else viewModel.done(undo)
    }
    SnackbarHost(host)
}
