package app.ajimi.ui.takeout

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.takeout.TakeoutFiles
import app.ajimi.data.takeout.TakeoutImporter
import app.ajimi.domain.takeout.ExistingRestaurant
import app.ajimi.domain.takeout.ListDestination
import app.ajimi.domain.takeout.SavedList
import app.ajimi.domain.takeout.TakeoutImportPlan
import app.ajimi.domain.takeout.TakeoutImportPlanner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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
    data class Choose(val choices: List<ListChoice>, val plan: TakeoutImportPlan, val unreadable: Int) : TakeoutImportState
    data class Importing(val done: Int, val total: Int) : TakeoutImportState
    data class Done(val plan: TakeoutImportPlan) : TakeoutImportState
    data object Failed : TakeoutImportState
}

@HiltViewModel
class TakeoutImportViewModel @Inject constructor(private val files: TakeoutFiles, private val importer: TakeoutImporter) : ViewModel() {

    private val mutable = MutableStateFlow<TakeoutImportState>(TakeoutImportState.Pick())
    val state: StateFlow<TakeoutImportState> = mutable.asStateFlow()

    private var existing: List<ExistingRestaurant> = emptyList()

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
            existing = importer.existing()
            val choices = lists.map { ListChoice(it, TakeoutImportPlanner.guess(it.name)) }
            mutable.value = TakeoutImportState.Choose(choices, plan(choices), read.unreadable)
        }
    }

    fun onDestination(index: Int, destination: ListDestination) {
        val current = mutable.value as? TakeoutImportState.Choose ?: return
        val choices = current.choices.toMutableList().also { it[index] = it[index].copy(destination = destination) }
        mutable.value = current.copy(choices = choices)
        viewModelScope.launch {
            val plan = plan(choices)
            mutable.update { state ->
                if (state is TakeoutImportState.Choose &&
                    state.choices == choices
                ) {
                    state.copy(plan = plan)
                } else {
                    state
                }
            }
        }
    }

    fun import() {
        val current = mutable.value as? TakeoutImportState.Choose ?: return
        if (current.plan.isEmpty) return
        viewModelScope.launch {
            // On repart du carnet tel qu'il est maintenant : l'autre téléphone a pu ajouter des restos entre-temps.
            existing = importer.existing()
            val plan = plan(current.choices)
            mutable.value = TakeoutImportState.Importing(0, plan.toCreate.size + plan.toMarkTried.size)
            runCatching {
                importer.apply(plan) { done, total -> mutable.value = TakeoutImportState.Importing(done, total) }
            }.onSuccess { mutable.value = TakeoutImportState.Done(plan) }
                .onFailure { mutable.value = TakeoutImportState.Failed }
        }
    }

    fun restart() {
        if (mutable.value !is TakeoutImportState.Importing) mutable.value = TakeoutImportState.Pick()
    }

    private suspend fun plan(choices: List<ListChoice>): TakeoutImportPlan = withContext(Dispatchers.Default) {
        TakeoutImportPlanner.plan(choices.map { it.list to it.destination }, existing)
    }
}
