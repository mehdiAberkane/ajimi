package app.ajimi.ui.outing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.ajimi.data.OutingRepository
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.UndoInbox
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.outing.LateReminder
import app.ajimi.domain.outing.OutingDraft
import app.ajimi.domain.outing.OutingError
import app.ajimi.domain.outing.OutingForm
import app.ajimi.domain.outing.OutingTime
import app.ajimi.domain.outing.Reminder
import app.ajimi.domain.text.TextKey
import app.ajimi.ui.components.FormDraft
import app.ajimi.ui.components.SaveFailure
import app.ajimi.ui.components.launchSave
import app.ajimi.ui.navigation.OutingEditRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

@Serializable
data class RestaurantChoice(val id: String, val name: String)

data class OutingEditState(
    val loaded: Boolean = false,
    val draft: OutingDraft = OutingDraft(date = LocalDate.now()),
    /** Le resto choisi ; `null` : la sortie est nommée par le texte tapé ([OutingDraft.title]). */
    val restaurant: RestaurantChoice? = null,
    val suggestions: List<RestaurantChoice> = emptyList(),
    val errors: Set<OutingError> = emptySet(),
    val busy: Boolean = false,
    /** Le dernier enregistrement a échoué : la saisie est gardée. */
    val failed: SaveFailure? = null,
)

/** Les restos du carnet dont le nom contient [query], accents et casse ignorés. */
internal fun suggest(restaurants: List<RestaurantChoice>, query: String, max: Int = 6): List<RestaurantChoice> {
    val key = TextKey.of(query)
    if (key.isBlank()) return emptyList()
    return restaurants.asSequence()
        .filter { TextKey.of(it.name).contains(key) }
        .sortedWith(compareBy<RestaurantChoice> { !TextKey.of(it.name).startsWith(key) }.thenBy { TextKey.of(it.name) })
        .take(max)
        .toList()
}

/** Ce qu'on préremplit dans l'appli d'agenda du téléphone. */
data class PhoneEvent(val title: String, val location: String, val note: String, val startMillis: Long, val endMillis: Long)

internal fun phoneEvent(draft: OutingDraft, restaurantName: String?, address: String, zone: ZoneId): PhoneEvent {
    val start = OutingTime.start(draft.date.toEpochDay(), draft.time.toSecondOfDay() / 60, zone)
    return PhoneEvent(
        title = restaurantName ?: draft.title.trim(),
        location = address,
        note = draft.note.trim(),
        startMillis = start.toEpochMilli(),
        endMillis = start.plus(Duration.ofHours(2)).toEpochMilli(),
    )
}

/** Ce qui est saisi, gardé si Android ferme l'app. */
@Serializable
private data class SavedOuting(
    val restaurant: RestaurantChoice?,
    val restaurantId: String,
    val title: String,
    val day: Long,
    val minute: Int,
    val note: String,
    val reminder: Reminder,
) {
    fun toState() = OutingEditState(
        loaded = true,
        draft = OutingDraft(restaurantId, title, FieldBounds.day(day), OutingTime.time(minute), note, reminder),
        restaurant = restaurant,
    )
}

private fun saved(state: OutingEditState) = with(state.draft) {
    SavedOuting(state.restaurant, restaurantId, title, date.toEpochDay(), time.toSecondOfDay() / 60, note, reminder)
}

@HiltViewModel
class OutingEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val outings: OutingRepository,
    private val restaurants: RestaurantRepository,
    private val undo: UndoInbox,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<OutingEditRoute>()
    val isNew = route.id == null

    private val mutable = MutableStateFlow(OutingEditState())
    val state: StateFlow<OutingEditState> = mutable.asStateFlow()

    private val form = FormDraft(savedStateHandle, SavedOuting.serializer()) { mutable.value.takeIf { it.loaded }?.let(::saved) }

    /** Il y a une saisie à perdre. */
    val changed: Boolean get() = form.changed

    /** À dire sous le choix du rappel ; rien pour une sortie déjà enregistrée dont ni l'heure ni le rappel n'ont changé. */
    fun lateReminder(draft: OutingDraft, now: Instant = Instant.now()): LateReminder? {
        val day = draft.date.toEpochDay()
        val minute = draft.time.toSecondOfDay() / 60
        val before = form.initial
        if (!isNew && before != null && before.day == day && before.minute == minute && before.reminder == draft.reminder) return null
        return OutingTime.lateReminder(day, minute, draft.reminder.minutes, ZoneId.systemDefault(), now)
    }

    private var all: List<RestaurantChoice> = emptyList()

    init {
        viewModelScope.launch {
            all = restaurants.observeLists().first().let { lists ->
                (lists.toTry + lists.tried).map { RestaurantChoice(it.restaurant.id, it.restaurant.name) }
            }
            form.restored?.let {
                mutable.value = it.toState()
                return@launch
            }
            val existing = route.id?.let { outings.row(it) }
            val opened = if (existing != null) {
                val o = existing.outing
                OutingEditState(
                    loaded = true,
                    draft = OutingDraft(
                        restaurantId = o.restaurantId,
                        title = o.title,
                        date = FieldBounds.day(o.dateEpochDay),
                        time = OutingTime.time(o.minuteOfDay),
                        note = o.note,
                        reminder = Reminder.of(o.reminderMinutes),
                    ),
                    restaurant = existing.restaurantName?.let { RestaurantChoice(o.restaurantId, it) },
                )
            } else {
                val chosen = route.restaurantId?.let { id -> all.firstOrNull { it.id == id } }
                OutingEditState(
                    loaded = true,
                    draft = OutingDraft(
                        restaurantId = chosen?.id.orEmpty(),
                        date = route.dateEpochDay?.let(FieldBounds::day) ?: LocalDate.now(),
                    ),
                    restaurant = chosen,
                )
            }
            form.initial = saved(opened)
            mutable.value = opened
        }
    }

    /** Le texte tapé : il nomme la sortie tant qu'aucun resto n'est choisi, et propose des restos du carnet. */
    fun query(text: String) {
        val value = text.take(OutingForm.MAX_TITLE + 20)
        mutable.update { it.copy(draft = it.draft.copy(title = value), errors = emptySet()) }
        viewModelScope.launch {
            val found = withContext(Dispatchers.Default) { suggest(all, value) }
            mutable.update { if (it.draft.title == value) it.copy(suggestions = found) else it }
        }
    }

    fun pick(choice: RestaurantChoice) = mutable.update {
        it.copy(
            restaurant = choice,
            draft = it.draft.copy(restaurantId = choice.id, title = ""),
            suggestions = emptyList(),
            errors = emptySet(),
        )
    }

    fun clearRestaurant() = mutable.update { it.copy(restaurant = null, draft = it.draft.copy(restaurantId = "")) }

    fun date(epochDay: Long) = mutable.update { it.copy(draft = it.draft.copy(date = FieldBounds.day(epochDay))) }
    fun time(hour: Int, minute: Int) = mutable.update { it.copy(draft = it.draft.copy(time = LocalTime.of(hour, minute))) }
    fun note(value: String) =
        mutable.update { it.copy(draft = it.draft.copy(note = value.take(OutingForm.MAX_NOTE + 20)), errors = emptySet()) }
    fun reminder(value: Reminder) = mutable.update { it.copy(draft = it.draft.copy(reminder = value)) }

    /** La sortie telle qu'affichée, pour l'agenda du téléphone. */
    fun phoneEvent(onReady: (PhoneEvent) -> Unit) {
        val current = mutable.value
        viewModelScope.launch {
            val place = current.restaurant?.let { restaurants.get(it.id) }
            onReady(phoneEvent(current.draft, current.restaurant?.name, place?.address.orEmpty(), ZoneId.systemDefault()))
        }
    }

    fun save(onDone: () -> Unit) {
        val current = mutable.value
        if (current.busy || !current.loaded) return
        when (val result = OutingForm.validate(current.draft)) {
            is OutingForm.Result.Invalid -> mutable.update { it.copy(errors = result.errors) }
            is OutingForm.Result.Valid -> {
                mutable.update { it.copy(busy = true, failed = null) }
                launchSave(onFailed = { why -> mutable.update { it.copy(busy = false, failed = why) } }) {
                    outings.save(route.id, result.fields)
                    onDone()
                }
            }
        }
    }

    fun delete(onDone: () -> Unit) {
        val id = route.id ?: return
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, failed = null) }
        launchSave(onFailed = { why -> mutable.update { it.copy(busy = false, failed = why) } }) {
            undo.deleting(EntityType.OUTING, id) { outings.delete(id) }
            onDone()
        }
    }
}
