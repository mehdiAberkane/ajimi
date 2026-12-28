package app.ajimi.ui.booklet

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.booklet.BookletSource
import app.ajimi.data.booklet.BookletWriter
import app.ajimi.domain.booklet.Booklet
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface BookletState {
    data object Idle : BookletState
    data class Writing(val done: Int, val total: Int) : BookletState
    data class Done(val file: Uri, val booklet: Booklet) : BookletState
    data object Failed : BookletState
}

@HiltViewModel
class BookletViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val source: BookletSource,
    private val writer: BookletWriter,
) : ViewModel() {
    private val mutable = MutableStateFlow<BookletState>(BookletState.Idle)
    val state: StateFlow<BookletState> = mutable.asStateFlow()
    private var job: Job? = null

    // Gardé pendant le choix du fichier : Android peut fermer l'appli entre-temps.
    fun askList(id: String, title: String) = ask(id, null, title)
    fun askYear(year: Int, title: String) = ask(null, year, title)

    private fun ask(list: String?, year: Int?, title: String) {
        saved[KEY_LIST] = list
        saved[KEY_YEAR] = year
        saved[KEY_TITLE] = title
    }

    fun write(target: Uri) {
        if (mutable.value is BookletState.Writing) return
        val title = saved.get<String>(KEY_TITLE) ?: return
        val list = saved.get<String>(KEY_LIST)
        val year = saved.get<Int>(KEY_YEAR)
        mutable.value = BookletState.Writing(0, 0)
        job = viewModelScope.launch {
            try {
                val booklet = if (list != null) source.ofList(list, title) else source.ofYear(checkNotNull(year), title)
                val written = writer.write(booklet, target) { mutable.value = BookletState.Writing(it, booklet.places.size) }
                mutable.value = BookletState.Done(target, written)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Le type seul : le message pourrait contenir un bout du carnet.
                Log.w("Ajimi", "Livret impossible : ${e.javaClass.simpleName}")
                mutable.value = BookletState.Failed
            }
        }
    }

    /** Ferme la fenêtre ; un livret en cours d'écriture est abandonné. */
    fun close() {
        job?.cancel()
        mutable.value = BookletState.Idle
    }

    private companion object {
        const val KEY_LIST = "list"
        const val KEY_YEAR = "year"
        const val KEY_TITLE = "title"
    }
}

/** De quoi enregistrer un livret PDF depuis un écran : choix du fichier, avancée et résultat (AJI-165). */
class BookletExport internal constructor(private val viewModel: BookletViewModel, private val pick: (String) -> Unit) {
    fun ofList(id: String, name: String) {
        viewModel.askList(id, name)
        pick(Booklet.fileName(name))
    }

    fun ofYear(year: Int, title: String) {
        viewModel.askYear(year, title)
        pick(Booklet.fileName(title))
    }
}

@Composable
fun rememberBookletExport(viewModel: BookletViewModel = hiltViewModel()): BookletExport {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PDF)) { uri -> uri?.let(viewModel::write) }
    BookletDialog(
        state,
        onOpen = { file ->
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(file, PDF).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            runCatching { context.startActivity(view) }
                .onFailure { Toast.makeText(context, R.string.booklet_no_reader, Toast.LENGTH_SHORT).show() }
        },
        onClose = viewModel::close,
    )
    return BookletExport(viewModel) { name ->
        runCatching { create.launch(name) }
            .onFailure { Toast.makeText(context, R.string.booklet_failed, Toast.LENGTH_SHORT).show() }
    }
}

@Composable
private fun BookletDialog(state: BookletState, onOpen: (Uri) -> Unit, onClose: () -> Unit) {
    when (state) {
        BookletState.Idle -> Unit
        is BookletState.Writing -> AlertDialog(
            // Un appui à côté n'abandonne pas le livret : seul « Annuler » le fait.
            onDismissRequest = {},
            title = { Text(stringResource(R.string.booklet_writing)) },
            text = {
                LinearProgressIndicator(
                    progress = { if (state.total == 0) 0f else state.done.toFloat() / state.total },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
        )
        is BookletState.Done -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.booklet_done)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val booklet = state.booklet
                    Text(pluralStringResource(R.plurals.lists_count, booklet.places.size, booklet.places.size))
                    if (booklet.photosLeftOut > 0) {
                        Text(
                            pluralStringResource(
                                R.plurals.booklet_photos_left,
                                booklet.photosLeftOut,
                                booklet.photosLeftOut,
                                Booklet.MAX_PHOTOS,
                            ),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onOpen(state.file) }) { Text(stringResource(R.string.booklet_open)) } },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        )
        BookletState.Failed -> AlertDialog(
            onDismissRequest = onClose,
            text = { Text(stringResource(R.string.booklet_failed)) },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        )
    }
}

private const val PDF = "application/pdf"
