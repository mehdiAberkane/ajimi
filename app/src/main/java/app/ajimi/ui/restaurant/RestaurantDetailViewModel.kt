package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.ui.navigation.RestaurantRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface RestaurantDetailState {
    data object Loading : RestaurantDetailState
    /** Supprimé, ici ou sur l'autre téléphone. */
    data object Gone : RestaurantDetailState
    data class Loaded(val restaurant: RestaurantEntity) : RestaurantDetailState
}

@HiltViewModel
class RestaurantDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: RestaurantRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<RestaurantRoute>().id

    val state: StateFlow<RestaurantDetailState> = repository.observe(id)
        .map { it?.let(RestaurantDetailState::Loaded) ?: RestaurantDetailState.Gone }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RestaurantDetailState.Loading)

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            repository.delete(id)
            onDone()
        }
    }
}
