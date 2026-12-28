package app.ajimi.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Un long formulaire : la saisie défile, « Enregistrer » reste en bas, au-dessus du clavier (AJI-166). */
@Composable
internal fun LongForm(
    saveLabel: String,
    onSave: () -> Unit,
    busy: Boolean,
    failed: SaveFailure?,
    spacing: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
        HorizontalDivider()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            SaveFailed(failed)
            Button(onClick = onSave, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(saveLabel) }
        }
    }
}

/** De quoi amener l'utilisateur au champ à corriger : [K] nomme les champs du formulaire. */
internal class FieldFocus<K>(private val scope: CoroutineScope) {
    private class Target(val focus: FocusRequester = FocusRequester(), val view: BringIntoViewRequester = BringIntoViewRequester())

    private val targets = mutableMapOf<K, Target>()

    /** À poser sur le champ [key]. */
    fun on(key: K): Modifier = targets.getOrPut(key, ::Target).let { Modifier.bringIntoViewRequester(it.view).focusRequester(it.focus) }

    /** Place le curseur dans [key] et le fait apparaître, même s'il avait déjà le curseur et qu'on a défilé plus loin. */
    fun show(key: K) {
        val target = targets[key] ?: return
        target.focus.requestFocus()
        scope.launch { target.view.bringIntoView() }
    }
}

@Composable
internal fun <K> rememberFieldFocus(): FieldFocus<K> {
    val scope = rememberCoroutineScope()
    return remember(scope) { FieldFocus(scope) }
}
