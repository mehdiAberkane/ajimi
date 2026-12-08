package app.ajimi.ui.restaurant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.RestaurantLists
import app.ajimi.data.RestaurantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class RestaurantListViewModel @Inject constructor(repository: RestaurantRepository) : ViewModel() {
    /** `null` tant que la base n'a pas répondu, pour ne pas afficher « vide » une fraction de seconde. */
    val lists: StateFlow<RestaurantLists?> = repository.observeLists()
        .map<RestaurantLists, RestaurantLists?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
