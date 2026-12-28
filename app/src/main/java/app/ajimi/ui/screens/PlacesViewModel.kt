package app.ajimi.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.R
import app.ajimi.data.places.AndroidApp
import app.ajimi.data.places.PlaceIdCounts
import app.ajimi.data.places.PlaceIdRun
import app.ajimi.data.places.PlaceIdSearch
import app.ajimi.data.places.PlacesAccess
import app.ajimi.data.places.PlacesApi
import app.ajimi.data.places.PlacesKey
import app.ajimi.data.places.PlacesRefusal
import app.ajimi.data.places.PlacesRefusedException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/** Pourquoi une clé Google n'a pas été prise. */
enum class PlacesKeyProblem(val message: Int) {
    NOT_A_KEY(R.string.places_key_not_a_key),
    INVALID(R.string.places_key_invalid),
    BLOCKED(R.string.places_key_blocked),
    MAPS_TOOLS_DISABLED(R.string.places_key_maps_tools_disabled),
    PLACES_DISABLED(R.string.places_key_places_disabled),
    QUOTA(R.string.places_key_quota),
    NETWORK(R.string.places_key_network),
}

/** La fenêtre de la clé : fermée, en saisie, en essai, ou refusée. */
sealed interface PlacesKeyDialog {
    data object Closed : PlacesKeyDialog
    data object Editing : PlacesKeyDialog
    data object Checking : PlacesKeyDialog
    data class Failed(val problem: PlacesKeyProblem) : PlacesKeyDialog
}

internal fun problemOf(e: Exception): PlacesKeyProblem = when (e) {
    is IllegalArgumentException -> PlacesKeyProblem.NOT_A_KEY
    is PlacesRefusedException -> when (e.reason) {
        PlacesRefusal.INVALID_KEY -> PlacesKeyProblem.INVALID
        PlacesRefusal.BLOCKED -> PlacesKeyProblem.BLOCKED
        PlacesRefusal.QUOTA -> PlacesKeyProblem.QUOTA
        PlacesRefusal.API_DISABLED ->
            if (e.api == PlacesApi.MAPS_TOOLS) PlacesKeyProblem.MAPS_TOOLS_DISABLED else PlacesKeyProblem.PLACES_DISABLED
    }
    else -> PlacesKeyProblem.NETWORK
}

@HiltViewModel
class PlacesViewModel internal constructor(private val key: PlacesKey, val app: AndroidApp?, private val search: PlaceIdSearch) :
    ViewModel() {
    @Inject constructor(access: PlacesAccess) : this(access.key, access.app, access.search)

    val isSet: StateFlow<Boolean?> = key.isSet

    val counts: StateFlow<PlaceIdCounts> = search.counts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaceIdCounts())
    val run: StateFlow<PlaceIdRun> = search.state

    fun findPlaces() = search.start()

    fun retryUnresolved() = search.retryUnresolved()

    fun stopFinding() = search.stop()

    private val _dialog = MutableStateFlow<PlacesKeyDialog>(PlacesKeyDialog.Closed)
    val dialog: StateFlow<PlacesKeyDialog> = _dialog.asStateFlow()

    init {
        viewModelScope.launch { key.get() }
    }

    fun open() {
        _dialog.value = PlacesKeyDialog.Editing
    }

    fun close() {
        if (_dialog.value != PlacesKeyDialog.Checking) _dialog.value = PlacesKeyDialog.Closed
    }

    fun save(value: String) {
        if (_dialog.value == PlacesKeyDialog.Checking) return
        _dialog.value = PlacesKeyDialog.Checking
        viewModelScope.launch {
            _dialog.value = try {
                key.set(value)
                PlacesKeyDialog.Closed
            } catch (e: IllegalArgumentException) {
                PlacesKeyDialog.Failed(problemOf(e))
            } catch (e: IOException) {
                PlacesKeyDialog.Failed(problemOf(e))
            }
        }
    }

    fun clear() {
        viewModelScope.launch {
            key.clear()
            _dialog.value = PlacesKeyDialog.Closed
        }
    }
}
