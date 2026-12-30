package app.ajimi.ui.person

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.PersonRepository
import app.ajimi.data.UndoInbox
import app.ajimi.data.local.PersonEntity
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.PersonVisit
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.person.Diet
import app.ajimi.ui.navigation.PersonRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PeopleViewModel @Inject constructor(repository: PersonRepository) : ViewModel() {
    val people: StateFlow<List<PersonSummary>?> = repository.observeAll()
        .map<List<PersonSummary>, List<PersonSummary>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

sealed interface PersonState {
    data object Loading : PersonState
    data object Gone : PersonState
    data class Loaded(val person: PersonEntity, val visits: List<PersonVisit>) : PersonState
}

@HiltViewModel
class PersonViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PersonRepository,
    private val undo: UndoInbox,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<PersonRoute>().id

    val state: StateFlow<PersonState> = combine(repository.observe(id), repository.observeVisits(id)) { person, visits ->
        person?.let { PersonState.Loaded(it, visits) } ?: PersonState.Gone
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonState.Loading)

    fun rename(name: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(repository.rename(id, name)) }
    }

    fun toggleDiet(diet: Diet) {
        viewModelScope.launch { repository.toggleDiet(id, diet) }
    }

    fun delete() {
        viewModelScope.launch {
            undo.deleting(EntityType.PERSON, id) { repository.delete(id) }
        }
    }
}
