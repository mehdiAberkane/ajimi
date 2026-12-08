package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.VisitRepository
import app.ajimi.domain.visit.Money
import app.ajimi.domain.visit.VisitDraft
import app.ajimi.domain.visit.VisitError
import app.ajimi.domain.visit.VisitForm
import app.ajimi.ui.navigation.VisitEditRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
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
    val errors: Set<VisitError> = emptySet(),
    val busy: Boolean = false,
)

@HiltViewModel
class VisitEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: VisitRepository,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<VisitEditRoute>()
    val isNew = route.visitId == null

    private val mutable = MutableStateFlow(VisitEditState(loaded = isNew))
    val state: StateFlow<VisitEditState> = mutable.asStateFlow()

    init {
        route.visitId?.let { id ->
            viewModelScope.launch {
                val visit = repository.get(id)
                val draft = visit?.let { VisitDraft(it.dateEpochDay, Money.input(it.pricePaidCents), it.comment) }
                mutable.update { it.copy(loaded = true, draft = draft ?: it.draft) }
            }
        }
    }

    fun edit(change: (VisitDraft) -> VisitDraft) = mutable.update { it.copy(draft = change(it.draft), errors = emptySet()) }

    fun score(score: Int?) = mutable.update { it.copy(score = score) }

    fun save(onSaved: () -> Unit) {
        val current = mutable.value
        if (current.busy || !current.loaded) return
        when (val result = VisitForm.validate(current.draft, today())) {
            is VisitForm.Result.Invalid -> mutable.update { it.copy(errors = result.errors) }
            is VisitForm.Result.Valid -> {
                mutable.update { it.copy(busy = true) }
                viewModelScope.launch {
                    val id = repository.save(route.visitId, route.restaurantId, result.fields)
                    if (isNew && current.score != null) repository.rate(id, current.score)
                    mutable.update { it.copy(busy = false) }
                    onSaved()
                }
            }
        }
    }
}
