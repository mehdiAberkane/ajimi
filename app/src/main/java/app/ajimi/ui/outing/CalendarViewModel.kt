package app.ajimi.ui.outing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.OutingRepository
import app.ajimi.data.local.OutingRow
import app.ajimi.domain.outing.MonthGrid
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

data class CalendarState(
    val month: YearMonth,
    val selected: LocalDate,
    val today: LocalDate,
    val weeks: List<List<LocalDate?>>,
    /** Epoch day → sorties de ce jour, dans l'ordre des heures. */
    val outings: Map<Long, List<OutingRow>>,
    /** Une sortie à venir a un rappel : utile pour proposer d'autoriser les notifications. */
    val hasUpcomingReminder: Boolean,
) {
    val ofSelectedDay: List<OutingRow> get() = outings[selected.toEpochDay()].orEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(repository: OutingRepository) : ViewModel() {
    private val today = LocalDate.now()
    private val month = MutableStateFlow(YearMonth.from(today))
    private val selected = MutableStateFlow(today)

    private val ofMonth = month.flatMapLatest { m ->
        repository.observeBetween(m.atDay(1), m.atEndOfMonth()).map { m to it }
    }
    private val upcomingReminder = repository.observeFrom(today).map { rows -> rows.any { it.outing.reminderMinutes != null } }

    val state: StateFlow<CalendarState?> = combine(ofMonth, selected, upcomingReminder) { (m, rows), day, reminder ->
        CalendarState(
            month = m,
            selected = day,
            today = today,
            weeks = MonthGrid.of(m),
            outings = rows.groupBy { it.outing.dateEpochDay },
            hasUpcomingReminder = reminder,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun previousMonth() = changeMonth(-1)
    fun nextMonth() = changeMonth(1)

    private fun changeMonth(delta: Long) {
        val next = month.value.plusMonths(delta)
        month.value = next
        // Le jour choisi suit : aujourd'hui dans le mois courant, sinon le 1er.
        selected.value = if (YearMonth.from(today) == next) today else next.atDay(1)
    }

    fun select(day: LocalDate) = selected.update { day }
}
