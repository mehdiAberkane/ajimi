package app.ajimi.ui.outing

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.data.local.OutingRow
import app.ajimi.data.outing.OutingReminderWorker
import app.ajimi.domain.outing.OutingTime
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.Shown
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun CalendarScreen(onPlan: (epochDay: Long) -> Unit, onOpen: (outingId: String) -> Unit, viewModel: CalendarViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val current = state ?: return
    val locale = AppLanguage.locale

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (current.hasUpcomingReminder) NotificationsBanner()
        MonthHeader(current, locale, viewModel::previousMonth, viewModel::nextMonth)
        // Le mois glisse du côté d'où il vient ; pendant ce temps, l'ancien garde ses propres sorties.
        AnimatedContent(
            targetState = current,
            contentKey = { it.month },
            transitionSpec = {
                val side = if (targetState.month > initialState.month) 1 else -1
                slideInHorizontally { it * side } + fadeIn() togetherWith slideOutHorizontally { -it * side } + fadeOut()
            },
            label = "mois",
            modifier = Modifier.monthSwipe(onPrevious = viewModel::previousMonth, onNext = viewModel::nextMonth),
        ) { shown -> MonthGridView(shown, locale, viewModel::select) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                current.selected.format(
                    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale),
                ).replaceFirstChar {
                    it.titlecase(locale)
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = viewModel::backToToday, enabled = current.selected != current.today) {
                Text(stringResource(R.string.calendar_today))
            }
        }
        val outings = current.ofSelectedDay
        if (outings.isEmpty()) {
            Text(stringResource(R.string.outing_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        outings.forEach { OutingCard(it, onClick = { onOpen(it.outing.id) }) }
        Button(onClick = { onPlan(current.selected.toEpochDay()) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.outing_plan))
        }
    }
}

/** Balayer vers la gauche passe au mois suivant, vers la droite au précédent, comme on tourne une page (AJI-166). */
@Composable
private fun Modifier.monthSwipe(onPrevious: () -> Unit, onNext: () -> Unit): Modifier {
    val previous by rememberUpdatedState(onPrevious)
    val next by rememberUpdatedState(onNext)
    return pointerInput(Unit) {
        var moved = 0f
        detectHorizontalDragGestures(
            onDragStart = { moved = 0f },
            onDragEnd = {
                when {
                    moved <= -SWIPE.toPx() -> next()
                    moved >= SWIPE.toPx() -> previous()
                }
            },
        ) { change, amount ->
            change.consume()
            moved += amount
        }
    }
}

/** Assez pour ne pas changer de mois par mégarde en touchant un jour. */
private val SWIPE = 48.dp

/** Sans l'autorisation des notifications, les rappels ne s'affichent pas : on le dit, avec de quoi l'accorder. */
@Composable
private fun NotificationsBanner() {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(OutingReminderWorker.canNotify(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = OutingReminderWorker.canNotify(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = OutingReminderWorker.canNotify(context)
    }
    if (allowed) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.outing_notifications_off))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                TextButton(onClick = { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                    Text(stringResource(R.string.outing_notifications_allow))
                }
            }
        }
    }
}

@Composable
private fun MonthHeader(state: CalendarState, locale: Locale, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.outing_previous_month))
        }
        Text(
            state.month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).replaceFirstChar { it.titlecase(locale) },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.outing_next_month))
        }
    }
}

@Composable
private fun MonthGridView(state: CalendarState, locale: Locale, onSelect: (LocalDate) -> Unit) {
    Column {
        Row {
            DayOfWeek.entries.forEach { day ->
                Text(
                    day.getDisplayName(TextStyle.SHORT, locale).replaceFirstChar { it.titlecase(locale) },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        state.weeks.forEach { week ->
            Row {
                week.forEach { day ->
                    // Toute la case se touche, pas seulement le rond : 48 dp de haut au moins, même sur un petit écran (AJI-134).
                    Box(Modifier.weight(1f).height(52.dp)) {
                        if (day != null) DayCell(day, state, locale, onSelect)
                    }
                }
            }
        }
    }
}

/** « lundi 28 décembre, aujourd'hui, 1 sortie prévue » : à l'écran, seuls le chiffre et un point le disent. */
@Composable
private fun daySpoken(day: LocalDate, state: CalendarState, outings: Int, locale: Locale): String = listOfNotNull(
    day.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)),
    stringResource(R.string.calendar_today).takeIf { day == state.today },
    if (outings > 0) pluralStringResource(R.plurals.outing_day_count, outings, outings) else null,
).joinToString(", ")

@Composable
internal fun DayCell(day: LocalDate, state: CalendarState, locale: Locale, onSelect: (LocalDate) -> Unit) {
    val selected = day == state.selected
    val outings = state.outings[day.toEpochDay()].orEmpty().size
    val hasOuting = outings > 0
    val spoken = daySpoken(day, state, outings, locale)
    val colors = MaterialTheme.colorScheme
    val modifier = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .then(if (selected) Modifier.background(colors.primary) else Modifier)
        .then(if (day == state.today && !selected) Modifier.border(BorderStroke(1.dp, colors.primary), CircleShape) else Modifier)
    Box(
        Modifier.fillMaxSize().selectable(selected) { onSelect(day) }.semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(day.dayOfMonth.toString(), color = if (selected) colors.onPrimary else colors.onSurface)
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                !hasOuting -> androidx.compose.ui.graphics.Color.Transparent
                                selected -> colors.onPrimary
                                else -> colors.primary
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun OutingCard(row: OutingRow, onClick: () -> Unit) {
    val outing = row.outing
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                Shown.time(LocalContext.current, OutingTime.time(outing.minuteOfDay)),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(outingName(row), style = MaterialTheme.typography.titleMedium)
            if (outing.note.isNotBlank()) {
                Text(outing.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Le resto de la sortie, sinon son titre. */
@Composable
fun outingName(row: OutingRow): String =
    row.restaurantName?.takeIf { it.isNotBlank() } ?: row.outing.title.ifBlank { stringResource(R.string.outing_untitled) }
