package app.ajimi.ui.cuisine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.CuisineRepository
import app.ajimi.domain.cuisine.Cuisine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CuisinesViewModel @Inject constructor(private val repository: CuisineRepository) : ViewModel() {
    val cuisines: StateFlow<List<Cuisine>> = repository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun add(name: String) {
        viewModelScope.launch { repository.add(name) }
    }

    fun rename(from: String, to: String) {
        viewModelScope.launch { repository.rename(from, to) }
    }

    fun remove(name: String, replacement: String) {
        viewModelScope.launch { repository.remove(name, replacement) }
    }
}
