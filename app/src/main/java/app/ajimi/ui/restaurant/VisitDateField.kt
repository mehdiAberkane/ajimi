package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.ajimi.R
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.visit.VisitDate

private enum class DateKind(val label: Int) {
    DAY(R.string.visit_date_day),
    YEAR(R.string.visit_date_year),
    UNKNOWN(R.string.visit_date_none),
}

/**
 * La date d'une visite (AJI-175) : le jour, l'année seule, ou rien. Passer au jour ou à l'année demande lequel : l'app n'en
 * invente pas. Ce qu'on avait déjà choisi ici revient d'un appui.
 */
@Composable
internal fun VisitDateField(day: Long, year: Int?, onChange: (day: Long, year: Int?) -> Unit, modifier: Modifier = Modifier) {
    var lastDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var lastYear by rememberSaveable { mutableStateOf<Int?>(null) }
    var picking by rememberSaveable { mutableStateOf<DateKind?>(null) }
    val kind = when {
        VisitDate.isKnown(day) -> DateKind.DAY
        year != null -> DateKind.YEAR
        else -> DateKind.UNKNOWN
    }
    val choose = { to: DateKind ->
        if (to != kind) {
            if (kind == DateKind.DAY) lastDay = day
            if (kind == DateKind.YEAR) lastYear = year
            val knownDay = lastDay
            when {
                to == DateKind.UNKNOWN -> onChange(VisitDate.UNKNOWN, null)
                to == DateKind.DAY && knownDay != null -> onChange(knownDay, null)
                to == DateKind.YEAR && lastYear != null -> onChange(VisitDate.UNKNOWN, lastYear)
                else -> picking = to
            }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.visit_date), style = MaterialTheme.typography.labelLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            DateKind.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option == kind,
                    onClick = { choose(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, DateKind.entries.size),
                    icon = {},
                ) { Text(stringResource(option.label)) }
            }
        }
        if (kind != DateKind.UNKNOWN) {
            OutlinedButton(onClick = { picking = kind }, modifier = Modifier.fillMaxWidth()) { Text(visitDay(day, year)) }
        }
        if (kind != DateKind.DAY) {
            Text(
                stringResource(if (kind == DateKind.YEAR) R.string.visit_date_year_help else R.string.visit_date_none_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    when (picking) {
        DateKind.DAY -> DateDialog(
            initial = if (kind == DateKind.UNKNOWN) today() else VisitDate.sortDay(day, year),
            onPicked = {
                picking = null
                onChange(it, null)
            },
            onDismiss = { picking = null },
        )
        DateKind.YEAR -> YearDialog(
            selected = year,
            onPicked = {
                picking = null
                onChange(VisitDate.UNKNOWN, it)
            },
            onDismiss = { picking = null },
        )
        DateKind.UNKNOWN, null -> Unit
    }
}

/** Les années, de celle en cours à la plus ancienne : aucune à venir. */
@Composable
private fun YearDialog(selected: Int?, onPicked: (Int) -> Unit, onDismiss: () -> Unit) {
    val years = (FieldBounds.day(today()).year downTo FieldBounds.YEARS.first.toInt()).toList()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.visit_date_year_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp), rememberLazyListState(years.indexOf(selected).coerceAtLeast(0))) {
                items(years, key = { it }) { year ->
                    ListItem(
                        headlineContent = { Text(year.toString()) },
                        leadingContent = { RadioButton(selected = year == selected, onClick = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.selectable(year == selected, role = Role.RadioButton) { onPicked(year) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: Long, onPicked: (Long) -> Unit, onDismiss: () -> Unit) {
    val maxMillis = epochDayToUtcMillis(today())
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = epochDayToUtcMillis(initial),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= maxMillis
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { pickerState.selectedDateMillis?.let { onPicked(utcMillisToEpochDay(it)) } ?: onDismiss() }) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(pickerState) }
}
