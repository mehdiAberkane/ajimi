package app.ajimi.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.ajimi.R
import app.ajimi.ui.components.EmptyState

// Écrans vides du socle : AJI-5 (restos) et AJI-12 (« ce soir ? ») les remplissent.

@Composable
fun ToTryScreen() {
    EmptyState(stringResource(R.string.to_try_empty_title), stringResource(R.string.to_try_empty_body))
}

@Composable
fun TriedScreen() {
    EmptyState(stringResource(R.string.tried_empty_title), stringResource(R.string.tried_empty_body))
}

@Composable
fun TonightScreen() {
    EmptyState(stringResource(R.string.tonight_empty_title), stringResource(R.string.tonight_empty_body))
}
