package app.ajimi.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R

/**
 * « Version X disponible », en haut des onglets (AJI-176). La vérification part au lancement et au retour dans l'app, une
 * fois par jour au plus ; rien n'est téléchargé sans appui sur « Installer ». [visible] : faux sur les autres écrans, où un
 * formulaire a besoin de la place.
 */
@Composable
fun UpdateBanner(visible: Boolean, viewModel: UpdateViewModel = hiltViewModel()) {
    LifecycleStartEffect(viewModel) {
        viewModel.checkAtLaunch()
        onStopOrDispose { }
    }
    val offer by viewModel.offer.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val manifest = offer ?: return
    if (!visible) return
    val context = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.update_available, manifest.version),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            UpdateProgress(state, onOpenPermission = { context.startActivity(viewModel.permissionIntent()) })
            if (state !is UpdateUiState.Downloading) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.install(manifest) }) { Text(stringResource(R.string.update_install_short)) }
                    // La couleur des boutons se lit mal sur ce fond.
                    TextButton(
                        onClick = viewModel::later,
                        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                    ) { Text(stringResource(R.string.update_later)) }
                }
            }
        }
    }
}

/** Où en est l'installation, dans le bandeau comme dans les réglages. */
@Composable
internal fun UpdateProgress(state: UpdateUiState, onOpenPermission: () -> Unit) {
    when (state) {
        UpdateUiState.NeedsPermission -> {
            Text(stringResource(R.string.update_needs_permission))
            Button(onClick = onOpenPermission) { Text(stringResource(R.string.update_open_permission)) }
        }
        is UpdateUiState.Downloading -> {
            Text(stringResource(R.string.update_downloading))
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
        }
        UpdateUiState.WaitingForUser -> Text(stringResource(R.string.update_waiting_for_user))
        is UpdateUiState.Error -> Text(
            stringResource(
                when (state.reason) {
                    UpdateError.NETWORK -> R.string.update_error_network
                    UpdateError.INVALID_MANIFEST -> R.string.update_error_manifest
                    UpdateError.CHECKSUM -> R.string.update_error_checksum
                    UpdateError.INSTALL -> R.string.update_error_install
                },
            ),
            color = MaterialTheme.colorScheme.error,
        )
        else -> Unit
    }
}
