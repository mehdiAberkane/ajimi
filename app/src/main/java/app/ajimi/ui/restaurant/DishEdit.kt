package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.R
import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.UndoInbox
import app.ajimi.data.local.DishWishEntity
import app.ajimi.domain.dish.DishError
import app.ajimi.domain.dish.DishForm
import app.ajimi.domain.journal.EntityType
import app.ajimi.ui.components.ConfirmLeave
import app.ajimi.ui.components.FormDraft
import app.ajimi.ui.components.SaveFailed
import app.ajimi.ui.components.SaveFailure
import app.ajimi.ui.components.ScoreRow
import app.ajimi.ui.components.launchSave
import app.ajimi.ui.navigation.DishEditRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import javax.inject.Inject

data class DishEditState(
    val loaded: Boolean = false,
    val name: String = "",
    val comment: String = "",
    /** Ma note : chaque membre note le même plat depuis son téléphone. */
    val score: Int? = null,
    val errors: Set<DishError> = emptySet(),
    val busy: Boolean = false,
    /** Le dernier enregistrement a échoué : la saisie est gardée. */
    val failed: SaveFailure? = null,
)

/** Ce qui est saisi, gardé si Android ferme l'app. */
@Serializable
private data class SavedDish(val name: String = "", val comment: String = "", val score: Int? = null)

@HiltViewModel
class DishEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: DishRepository,
    dishWishes: DishWishRepository,
    private val undo: UndoInbox,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<DishEditRoute>()
    val isNew = route.dishId == null

    /** Les envies du resto, à reprendre en un geste pour un nouveau plat (AJI-98). */
    val wishes: StateFlow<List<DishWishEntity>> = (if (isNew) dishWishes.observeForVisit(route.visitId) else flowOf(emptyList()))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val mutable = MutableStateFlow(DishEditState())
    val state: StateFlow<DishEditState> = mutable.asStateFlow()

    private val form = FormDraft(savedStateHandle, SavedDish.serializer()) {
        mutable.value.takeIf { it.loaded }?.let { SavedDish(it.name, it.comment, it.score) }
    }

    /** Il y a une saisie à perdre. */
    val changed: Boolean get() = form.changed

    init {
        val restored = form.restored
        val id = route.dishId
        when {
            restored != null -> show(restored)
            id == null -> open(SavedDish())
            else -> viewModelScope.launch {
                val dish = repository.get(id)
                open(SavedDish(dish?.name.orEmpty(), dish?.comment.orEmpty(), repository.myScore(id)))
            }
        }
    }

    private fun open(dish: SavedDish) {
        form.initial = dish
        show(dish)
    }

    private fun show(dish: SavedDish) = mutable.update {
        it.copy(loaded = true, name = dish.name, comment = dish.comment, score = dish.score)
    }

    fun name(value: String) = mutable.update { it.copy(name = value.take(DishForm.NAME_MAX + 20), errors = emptySet()) }
    fun comment(value: String) = mutable.update { it.copy(comment = value.take(DishForm.COMMENT_MAX + 20), errors = emptySet()) }
    fun score(value: Int?) = mutable.update { it.copy(score = value) }

    fun save(onDone: () -> Unit) {
        val current = mutable.value
        if (current.busy || !current.loaded) return
        when (val result = DishForm.validate(current.name, current.comment)) {
            is DishForm.Result.Invalid -> mutable.update { it.copy(errors = result.errors) }
            is DishForm.Result.Valid -> {
                mutable.update { it.copy(busy = true, failed = null) }
                launchSave(onFailed = { why -> mutable.update { it.copy(busy = false, failed = why) } }) {
                    val id = repository.save(route.dishId, route.visitId, result.fields)
                    repository.rate(id, current.score)
                    onDone()
                }
            }
        }
    }

    fun delete(onDone: () -> Unit) {
        val id = route.dishId ?: return
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, failed = null) }
        launchSave(onFailed = { why -> mutable.update { it.copy(busy = false, failed = why) } }) {
            undo.deleting(EntityType.DISH, id) { repository.delete(id) }
            onDone()
        }
    }
}

@Composable
fun DishEditScreen(onDone: () -> Unit, viewModel: DishEditViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val wishes by viewModel.wishes.collectAsStateWithLifecycle()
    if (!state.loaded) return
    ConfirmLeave(viewModel.changed, onLeave = onDone)
    var deleting by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DishWishSuggestions(wishes, onPick = viewModel::name)
        OutlinedTextField(
            value = state.name,
            onValueChange = viewModel::name,
            label = { Text(stringResource(R.string.dish_name)) },
            isError = DishError.NAME_REQUIRED in state.errors,
            supportingText = if (DishError.NAME_REQUIRED in state.errors) {
                { Text(stringResource(R.string.dish_name_required)) }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.comment,
            onValueChange = viewModel::comment,
            label = { Text(stringResource(R.string.dish_comment)) },
            isError = DishError.TOO_LONG in state.errors,
            supportingText = { Text("${state.comment.length}/${DishForm.COMMENT_MAX}") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.your_score), style = MaterialTheme.typography.labelLarge)
        ScoreRow(stringResource(R.string.your_score), selected = state.score, onSelect = viewModel::score)

        SaveFailed(state.failed)
        Button(onClick = { viewModel.save(onDone) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.save))
        }
        if (!viewModel.isNew) {
            OutlinedButton(onClick = { deleting = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.delete)) }
        }
    }

    if (deleting) {
        ConfirmDialog(
            title = R.string.dish_delete_title,
            body = R.string.dish_delete_body,
            onConfirm = {
                deleting = false
                viewModel.delete(onDone)
            },
            onDismiss = { deleting = false },
        )
    }
}
