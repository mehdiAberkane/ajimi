package app.ajimi.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.ajimi.R
import app.ajimi.ui.components.EmptyState

// Écran vide du socle : AJI-12 (« ce soir ? ») le remplit.

@Composable
fun TonightScreen() {
    EmptyState(stringResource(R.string.tonight_empty_title), stringResource(R.string.tonight_empty_body))
}
