package app.ajimi.ui.outing

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.OutingRepository
import app.ajimi.data.local.OutingRow
import app.ajimi.domain.outing.MonthGrid
import app.ajimi.ui.Today
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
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
class CalendarViewModel @Inject constructor(
    private val repository: OutingRepository,
    private val saved: SavedStateHandle,
    private val today: Today,
) : ViewModel() {
    /** Le jour choisi (epoch), `null` pour aujourd'hui : il avance alors avec lui. Le mois affiché est toujours le sien. */
    private val chosen = saved.getStateFlow<Long?>(KEY_DAY, null)

    val state: StateFlow<CalendarState?> = combine(today.date, chosen) { now, day -> now to (day?.let(LocalDate::ofEpochDay) ?: now) }
        .flatMapLatest { (now, day) -> observe(now, day) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun observe(now: LocalDate, day: LocalDate): Flow<CalendarState> {
        val month = YearMonth.from(day)
        return combine(repository.observeBetween(month.atDay(1), month.atEndOfMonth()), repository.observeFrom(now)) { rows, upcoming ->
            CalendarState(
                month = month,
                selected = day,
                today = now,
                weeks = MonthGrid.of(month),
                outings = rows.groupBy { it.outing.dateEpochDay },
                hasUpcomingReminder = upcoming.any { it.outing.reminderMinutes != null },
            )
        }
    }

    fun previousMonth() = changeMonth(-1)
    fun nextMonth() = changeMonth(1)

    private fun changeMonth(delta: Long) {
        val now = today.now().toLocalDate()
        val next = YearMonth.from(chosen.value?.let(LocalDate::ofEpochDay) ?: now).plusMonths(delta)
        // Le jour choisi suit : aujourd'hui dans le mois courant, sinon le 1er.
        select(if (YearMonth.from(now) == next) now else next.atDay(1))
    }

    /** Revient au jour et au mois en cours. */
    fun backToToday() = select(today.now().toLocalDate())

    fun select(day: LocalDate) {
        saved[KEY_DAY] = day.toEpochDay().takeIf { day != today.now().toLocalDate() }
    }

    private companion object {
        const val KEY_DAY = "day"
    }
}
