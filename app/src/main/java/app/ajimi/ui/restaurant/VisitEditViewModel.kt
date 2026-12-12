package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.PersonRepository
import app.ajimi.data.VisitRepository
import app.ajimi.domain.person.PersonName
import app.ajimi.domain.visit.Criterion
import app.ajimi.domain.visit.Money
import app.ajimi.domain.visit.VisitDraft
import app.ajimi.domain.visit.VisitError
import app.ajimi.domain.visit.VisitForm
import app.ajimi.ui.navigation.VisitEditRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VisitEditState(
    val loaded: Boolean = false,
    val draft: VisitDraft = VisitDraft(today()),
    /** Ma note, donnée en même temps que la visite ; on peut aussi la donner plus tard depuis la fiche. */
    val score: Int? = null,
    val criteria: Map<Criterion, Int> = emptyMap(),
    /** « Avec qui » : des noms ; les personnes nouvelles sont créées à l'enregistrement. */
    val people: List<String> = emptyList(),
    val peopleQuery: String = "",
    val errors: Set<VisitError> = emptySet(),
    val busy: Boolean = false,
)

@HiltViewModel
class VisitEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: VisitRepository,
    private val persons: PersonRepository,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<VisitEditRoute>()
    val isNew = route.visitId == null

    private val mutable = MutableStateFlow(VisitEditState(loaded = isNew))
    val state: StateFlow<VisitEditState> = mutable.asStateFlow()

    /** Les noms du carnet de personnes, pour l'autocomplétion. */
    val knownPeople: StateFlow<List<String>> = persons.observeAll()
        .map { list -> list.map { it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        route.visitId?.let { id ->
            viewModelScope.launch {
                val visit = repository.get(id)
                val draft = visit?.let { VisitDraft(it.dateEpochDay, Money.input(it.pricePaidCents), it.comment) }
                val people = persons.peopleForVisit(id).map { it.name }
                mutable.update { it.copy(loaded = true, draft = draft ?: it.draft, people = people) }
            }
        }
    }

    fun edit(change: (VisitDraft) -> VisitDraft) = mutable.update { it.copy(draft = change(it.draft), errors = emptySet()) }

    fun score(score: Int?) = mutable.update { it.copy(score = score) }

    fun score(criterion: Criterion, score: Int?) = mutable.update {
        it.copy(criteria = if (score == null) it.criteria - criterion else it.criteria + (criterion to score))
    }

    fun peopleQuery(query: String) = mutable.update { it.copy(peopleQuery = query) }

    fun addPerson(name: String) = mutable.update { state ->
        val clean = PersonName.clean(name) ?: return@update state
        val already = state.people.any { PersonName.key(it) == PersonName.key(clean) }
        state.copy(people = if (already) state.people else state.people + clean, peopleQuery = "")
    }

    fun removePerson(name: String) = mutable.update { state -> state.copy(people = state.people - name) }

    fun save(onSaved: () -> Unit) {
        val current = mutable.value
        if (current.busy || !current.loaded) return
        when (val result = VisitForm.validate(current.draft, today())) {
            is VisitForm.Result.Invalid -> mutable.update { it.copy(errors = result.errors) }
            is VisitForm.Result.Valid -> {
                mutable.update { it.copy(busy = true) }
                viewModelScope.launch {
                    val id = repository.save(route.visitId, route.restaurantId, result.fields)
                    val personIds = current.people.mapNotNull { persons.findOrCreate(it) }.toSet()
                    persons.setVisitPeople(id, personIds)
                    if (isNew) {
                        if (current.score != null) repository.rate(id, current.score)
                        current.criteria.forEach { (criterion, score) -> repository.rate(id, criterion, score) }
                    }
                    mutable.update { it.copy(busy = false) }
                    onSaved()
                }
            }
        }
    }
}
