package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.hours.Closure
import app.ajimi.domain.hours.Closures
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.ui.components.Shown
import java.time.LocalDate

/** « 1 août 2027 – 15 août 2027 », ou le jour seul. */
@Composable
internal fun closureLabel(closure: Closure): String {
    val first = closure.first.format(Shown.day)
    return if (closure.first == closure.last) first else stringResource(R.string.closure_range, first, closure.last.format(Shown.day))
}

/** « Fermé jusqu'au 15 août 2027 », « Fermé aujourd'hui » ; `null` si le resto n'est pas en congés. */
@Composable
internal fun closedToday(closures: List<String>, today: LocalDate = LocalDate.now()): String? {
    val closure = Closures.on(closures, today) ?: return null
    if (closure.last == today) return stringResource(R.string.closure_today)
    return stringResource(R.string.closure_until, closure.last.format(Shown.day))
}

/** Les périodes de la fiche, et de quoi en ajouter une. Celles qui sont passées ne s'affichent plus. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClosuresField(closures: List<String>, onChange: (List<String>) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    val shown = Closures.upcoming(closures, today)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.closures_title), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { closure ->
                val label = closureLabel(closure)
                InputChip(
                    selected = true,
                    onClick = { onChange(closures - closure.wire) },
                    label = { Text(label) },
                    trailingIcon = {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.remove_person, label),
                            Modifier.size(InputChipDefaults.IconSize),
                        )
                    },
                )
            }
            OutlinedButton(onClick = { picking = true }, enabled = shown.size < Closures.MAX_COUNT) {
                Text(stringResource(R.string.closure_add))
            }
        }
        Text(
            stringResource(R.string.closures_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (picking) {
        ClosureDialog(
            today,
            onPicked = {
                picking = false
                onChange(Closures.add(closures, it, today))
            },
            onDismiss = { picking = false },
        )
    }
}

/** Le premier et le dernier jour. Un seul jour touché : fermé ce jour-là. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClosureDialog(today: LocalDate, onPicked: (Closure) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDateRangePickerState(
        yearRange = today.year..today.year + YEARS_AHEAD,
        // Une fermeture déjà commencée se note aussi : on peut partir d'un jour passé.
        selectableDates = object : SelectableDates {
            override fun isSelectableYear(year: Int) = year >= today.year
        },
    )
    val first = state.selectedStartDateMillis?.let(::utcMillisToEpochDay)?.let(FieldBounds::day)
    val last = state.selectedEndDateMillis?.let(::utcMillisToEpochDay)?.let(FieldBounds::day) ?: first
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { if (first != null && last != null) onPicked(Closure(first, last)) },
                enabled = first != null && last != null && last >= today,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DateRangePicker(
            state,
            Modifier.weight(1f),
            title = { Text(stringResource(R.string.closure_pick), Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
        )
    }
}

private const val YEARS_AHEAD = 2
