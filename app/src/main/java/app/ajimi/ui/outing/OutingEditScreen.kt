package app.ajimi.ui.outing

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.outing.OutingReminderWorker
import app.ajimi.domain.outing.OutingError
import app.ajimi.domain.outing.OutingForm
import app.ajimi.domain.outing.Reminder
import app.ajimi.ui.components.ConfirmLeave
import app.ajimi.ui.components.SaveFailed
import app.ajimi.ui.components.Shown
import app.ajimi.ui.restaurant.epochDayToUtcMillis
import app.ajimi.ui.restaurant.formatDay
import app.ajimi.ui.restaurant.utcMillisToEpochDay

@Composable
fun OutingEditScreen(onDone: () -> Unit, viewModel: OutingEditViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!state.loaded) return
    ConfirmLeave(viewModel.changed, onLeave = onDone)
    val context = LocalContext.current
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    // Le rappel a besoin des notifications : on les demande au moment d'enregistrer, puis on enregistre quoi qu'il arrive.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.save(onDone)
    }
    val save = {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            state.draft.reminder != Reminder.NONE && !OutingReminderWorker.canNotify(context)
        if (needsPermission && OutingForm.validate(state.draft) is OutingForm.Result.Valid) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.save(onDone)
        }
    }

    Column(
        Modifier
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RestaurantField(state, viewModel)

        Text(stringResource(R.string.outing_when), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pickingDate = true }, modifier = Modifier.weight(1f)) {
                Text(formatDay(state.draft.date.toEpochDay()))
            }
            OutlinedButton(onClick = { pickingTime = true }, modifier = Modifier.weight(1f)) {
                Text(Shown.time(LocalContext.current, state.draft.time))
            }
        }

        OutlinedTextField(
            value = state.draft.note,
            onValueChange = viewModel::note,
            label = { Text(stringResource(R.string.outing_note)) },
            isError = OutingError.NOTE_TOO_LONG in state.errors,
            supportingText = { Text("${state.draft.note.length}/${OutingForm.MAX_NOTE}") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )

        Text(stringResource(R.string.outing_reminder), style = MaterialTheme.typography.labelLarge)
        ReminderChoice(state.draft.reminder, viewModel::reminder)
        viewModel.lateReminder(state.draft)?.let { late ->
            Text(
                stringResource(
                    when (late.minutes) {
                        null -> R.string.outing_reminder_too_late
                        180 -> R.string.outing_reminder_late_3h
                        60 -> R.string.outing_reminder_late_1h
                        else -> R.string.outing_reminder_late_15min
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        SaveFailed(state.failed)
        Button(onClick = save, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.save))
        }
        if (!viewModel.isNew) {
            OutlinedButton(
                onClick = {
                    viewModel.phoneEvent { event ->
                        runCatching { context.startActivity(event.toIntent()) }
                            .onFailure { Toast.makeText(context, R.string.outing_phone_calendar_none, Toast.LENGTH_SHORT).show() }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.outing_phone_calendar)) }
            OutlinedButton(onClick = { deleting = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.outing_delete))
            }
        }
    }

    if (pickingDate) {
        DateDialog(state.draft.date.toEpochDay(), onPicked = {
            viewModel.date(it)
            pickingDate = false
        }, onDismiss = { pickingDate = false })
    }
    if (pickingTime) {
        TimeDialog(
            state.draft.time.hour,
            state.draft.time.minute,
            onPicked = { h, m ->
                viewModel.time(h, m)
                pickingTime = false
            },
            onDismiss = { pickingTime = false },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.outing_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    viewModel.delete(onDone)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Ouvre l'appli d'agenda sur un événement prérempli, que l'utilisateur valide : aucune permission n'est nécessaire. */
private fun PhoneEvent.toIntent() = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
    .putExtra(CalendarContract.Events.TITLE, title)
    .putExtra(CalendarContract.Events.EVENT_LOCATION, location)
    .putExtra(CalendarContract.Events.DESCRIPTION, note)
    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMillis)

@Composable
private fun RestaurantField(state: OutingEditState, viewModel: OutingEditViewModel) {
    val chosen = state.restaurant
    if (chosen != null) {
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.outing_restaurant), style = MaterialTheme.typography.labelSmall)
                    Text(chosen.name, style = MaterialTheme.typography.titleMedium)
                }
                TextButton(onClick = viewModel::clearRestaurant) { Text(stringResource(R.string.outing_change)) }
            }
        }
        return
    }
    val missing = OutingError.NOTHING_CHOSEN in state.errors
    OutlinedTextField(
        value = state.draft.title,
        onValueChange = viewModel::query,
        label = { Text(stringResource(R.string.outing_restaurant)) },
        isError = missing || OutingError.TITLE_TOO_LONG in state.errors,
        supportingText = { Text(stringResource(if (missing) R.string.outing_nothing_chosen else R.string.outing_restaurant_help)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.suggestions.isNotEmpty()) {
        Card(Modifier.fillMaxWidth()) {
            state.suggestions.forEachIndexed { index, choice ->
                if (index > 0) HorizontalDivider()
                Text(
                    choice.name,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.pick(choice) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun ReminderChoice(selected: Reminder, onSelect: (Reminder) -> Unit) {
    val options = listOf(
        Reminder.NONE to R.string.outing_reminder_none,
        Reminder.ONE_HOUR to R.string.outing_reminder_1h,
        Reminder.THREE_HOURS to R.string.outing_reminder_3h,
        Reminder.DAY_BEFORE to R.string.outing_reminder_day_before,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (reminder, label) ->
            SegmentedButton(
                selected = reminder == selected,
                onClick = { onSelect(reminder) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(stringResource(label), maxLines = 1) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(epochDay: Long, onPicked: (Long) -> Unit, onDismiss: () -> Unit) {
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = epochDayToUtcMillis(epochDay))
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(hour: Int, minute: Int, onPicked: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    val pickerState =
        rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPicked(pickerState.hour, pickerState.minute) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { TimePicker(pickerState) },
    )
}
