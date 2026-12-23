package app.ajimi.ui.components

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import app.ajimi.R
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * La saisie d'un formulaire (AJI-129) : gardée si Android ferme l'app pendant qu'on est ailleurs, et comparée à ce
 * qui était là à l'ouverture, pour ne pas la perdre d'un geste.
 * @param current la saisie en cours, ou `null` tant que le formulaire n'est pas chargé.
 */
internal class FormDraft<T : Any>(handle: SavedStateHandle, serializer: KSerializer<T>, private val current: () -> T?) {
    @Serializable
    private data class Saved<T>(val initial: T, val current: T)

    private val savedSerializer = Saved.serializer(serializer)
    private val saved: Saved<T>? = handle.get<Bundle>(SAVED_AS)?.getString(SAVED_AS)
        // Écrite par une autre version de l'app, elle peut ne plus se lire : on repart alors du formulaire vide.
        ?.let { text -> runCatching { json.decodeFromString(savedSerializer, text) }.getOrNull() }

    /** Ce qui était saisi quand Android a fermé l'app. */
    val restored: T? = saved?.current

    /** Le formulaire tel qu'à l'ouverture. À donner une fois chargé, avant de l'afficher. */
    var initial: T? = saved?.initial

    init {
        handle.setSavedStateProvider(SAVED_AS) {
            Bundle().apply {
                val start = initial
                val now = current()
                if (start != null && now != null) putString(SAVED_AS, json.encodeToString(savedSerializer, Saved(start, now)))
            }
        }
    }

    /** Vrai s'il y a quelque chose à perdre en quittant l'écran. */
    val changed: Boolean get() = current().let { it != null && initial != null && it != initial }

    private companion object {
        const val SAVED_AS = "form"
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Demande avant de perdre la saisie, au retour du téléphone comme à la flèche. */
@Composable
internal fun ConfirmLeave(changed: Boolean, onLeave: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = changed) { asking = true }
    if (!asking) return
    AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.leave_title)) },
        text = { Text(stringResource(R.string.leave_body)) },
        confirmButton = {
            TextButton(onClick = {
                asking = false
                onLeave()
            }) { Text(stringResource(R.string.leave_yes)) }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.leave_no)) } },
    )
}
