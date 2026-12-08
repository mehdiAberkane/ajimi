package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.restaurant.RestaurantDraft
import app.ajimi.domain.restaurant.RestaurantError
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.Tags
import app.ajimi.ui.navigation.RestaurantEditRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RestaurantEditState(
    val loaded: Boolean = false,
    val draft: RestaurantDraft = RestaurantDraft(),
    val errors: Set<RestaurantError> = emptySet(),
    val busy: Boolean = false,
)

internal fun RestaurantEntity.toDraft() = RestaurantDraft(
    name = name,
    address = address,
    district = district,
    cuisine = cuisine,
    priceLevel = priceLevel,
    tags = Tags.format(tags),
    recommendedBy = recommendedBy,
    note = note,
)

@HiltViewModel
class RestaurantEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: RestaurantRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<RestaurantEditRoute>().id
    val isNew = id == null

    private val mutable = MutableStateFlow(RestaurantEditState(loaded = isNew))
    val state: StateFlow<RestaurantEditState> = mutable.asStateFlow()

    init {
        if (id != null) {
            viewModelScope.launch {
                val draft = repository.get(id)?.toDraft() ?: RestaurantDraft()
                mutable.update { it.copy(loaded = true, draft = draft) }
            }
        }
    }

    fun edit(change: (RestaurantDraft) -> RestaurantDraft) =
        mutable.update { it.copy(draft = change(it.draft), errors = emptySet()) }

    fun save(onSaved: (String) -> Unit) {
        val current = mutable.value
        if (current.busy || !current.loaded) return
        when (val result = RestaurantForm.validate(current.draft)) {
            is RestaurantForm.Result.Invalid -> mutable.update { it.copy(errors = result.errors) }
            is RestaurantForm.Result.Valid -> {
                mutable.update { it.copy(busy = true) }
                viewModelScope.launch {
                    val savedId = repository.save(id, result.fields)
                    mutable.update { it.copy(busy = false) }
                    onSaved(savedId)
                }
            }
        }
    }
}
