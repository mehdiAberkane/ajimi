package app.ajimi.ui.takeout

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.takeout.TakeoutFiles
import app.ajimi.data.takeout.TakeoutImporter
import app.ajimi.domain.takeout.ListDestination
import app.ajimi.domain.takeout.NotebookPlaces
import app.ajimi.domain.takeout.SavedList
import app.ajimi.domain.takeout.TakeoutImportPlan
import app.ajimi.domain.takeout.TakeoutImportPlanner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ListChoice(val list: SavedList, val destination: ListDestination)

sealed interface TakeoutImportState {
    /** Rien de choisi ; [nothingFound] : les fichiers choisis ne contenaient aucune liste. */
    data class Pick(val nothingFound: Boolean = false) : TakeoutImportState
    data object Reading : TakeoutImportState
    data class Choose(
        val choices: List<ListChoice>,
        val plan: TakeoutImportPlan,
        val unreadable: Int,
        /** Pour les lieux de même nom qu'une fiche : est-ce la même ? Voir [TakeoutImportPlanner.plan]. */
        val answers: Map<String, Boolean> = emptyMap(),
    ) : TakeoutImportState
    data class Importing(val done: Int, val total: Int) : TakeoutImportState
    data class Done(val plan: TakeoutImportPlan) : TakeoutImportState
    data object Failed : TakeoutImportState
}

@HiltViewModel
class TakeoutImportViewModel @Inject constructor(
    private val files: TakeoutFiles,
    private val importer: TakeoutImporter,
    private val imports: TakeoutImports,
) : ViewModel() {

    private val mutable = imports.state
    val state: StateFlow<TakeoutImportState> = mutable.asStateFlow()

    private var notebook = NotebookPlaces()

    fun onFilesChosen(uris: List<Uri>) {
        if (uris.isEmpty() || mutable.value is TakeoutImportState.Importing) return
        mutable.value = TakeoutImportState.Reading
        viewModelScope.launch {
            val read = files.read(uris)
            val lists = read.lists.filter { it.places.isNotEmpty() }
            if (lists.isEmpty()) {
                mutable.value = TakeoutImportState.Pick(nothingFound = true)
                return@launch
            }
            notebook = importer.notebook()
            val choices = lists.map { ListChoice(it, TakeoutImportPlanner.guess(it.name)) }
            mutable.value = TakeoutImportState.Choose(choices, plan(choices, emptyMap()), read.unreadable)
        }
    }

    fun onDestination(index: Int, destination: ListDestination) {
        val current = mutable.value as? TakeoutImportState.Choose ?: return
        val choices = current.choices.toMutableList().also { it[index] = it[index].copy(destination = destination) }
        replan(current.copy(choices = choices))
    }

    /** « C'est le même » ou « Un autre lieu », pour un lieu qui porte le nom d'une fiche. */
    fun onSameName(placeKey: String, same: Boolean) {
        val current = mutable.value as? TakeoutImportState.Choose ?: return
        replan(current.copy(answers = current.answers + (placeKey to same)))
    }

    private fun replan(asked: TakeoutImportState.Choose) {
        mutable.value = asked
        viewModelScope.launch {
            val plan = plan(asked.choices, asked.answers)
            mutable.update { state ->
                val current = state is TakeoutImportState.Choose && state.choices == asked.choices && state.answers == asked.answers
                if (current) state.copy(plan = plan) else state
            }
        }
    }

    fun import() {
        val current = mutable.value as? TakeoutImportState.Choose ?: return
        if (current.plan.isEmpty) return
        // Les réponses affichées valent aussi pour les questions laissées telles quelles.
        val answers = current.plan.questions.associate { it.place.key to it.same } + current.answers
        val expected = current.plan.toCreate.size + current.plan.toMarkTried.size
        imports.start(current.choices.map { it.list to it.destination }, answers, expected)
    }

    fun restart() = imports.leave()

    override fun onCleared() = imports.leave()

    private suspend fun plan(choices: List<ListChoice>, answers: Map<String, Boolean>): TakeoutImportPlan =
        withContext(Dispatchers.Default) {
            TakeoutImportPlanner.plan(choices.map { it.list to it.destination }, notebook, answers)
        }
}
