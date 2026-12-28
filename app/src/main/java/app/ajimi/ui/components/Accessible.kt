package app.ajimi.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.ajimi.R

// Ce que TalkBack annonce, et la taille de ce qu'on touche (AJI-134).

/** Un texte dont l'écriture se lit mal à voix haute : « €€ » se dirait « euro euro ». */
@Composable
internal fun SpokenText(text: String, spoken: String, modifier: Modifier = Modifier) =
    Text(text, if (spoken == text) modifier else modifier.semantics { contentDescription = spoken })

/** « prix 2 sur 4 ». */
@Composable
internal fun spokenPrice(level: Int): String = stringResource(R.string.price_spoken, level.coerceIn(1, 4))

/** La ligne entière se coche : annoncée comme une case, « cochée » ou « non cochée ». À poser avec son `clickable`. */
internal fun Modifier.announcedAsCheckbox(checked: Boolean): Modifier = semantics {
    role = Role.Checkbox
    toggleableState = ToggleableState(checked)
}

/** Une ligne à toucher : toute la largeur, et 48 dp de haut au moins, comme le demande Android. */
internal fun Modifier.touchRow(): Modifier = fillMaxWidth().heightIn(min = 48.dp)
