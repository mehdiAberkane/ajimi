package app.ajimi.ui.takeout

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.takeout.ListDestination
import app.ajimi.domain.takeout.SameNameQuestion
import app.ajimi.domain.takeout.TakeoutImportPlan

private val TAKEOUT_TYPES = arrayOf(
    "application/zip",
    "application/x-zip-compressed",
    "text/csv",
    "text/comma-separated-values",
    "text/tab-separated-values",
    "text/plain",
    // Ce que répondent certains téléphones pour un .csv, dès qu'un tableur y est installé.
    "application/vnd.ms-excel",
    "application/octet-stream",
)

@Composable
fun TakeoutImportScreen(onDuplicates: () -> Unit, viewModel: TakeoutImportViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.onFilesChosen(uris)
    }

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (val s = state) {
            is TakeoutImportState.Pick -> {
                Text(stringResource(R.string.takeout_how))
                if (s.nothingFound) {
                    Text(stringResource(R.string.takeout_nothing_found), color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = { pick.launch(TAKEOUT_TYPES) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.takeout_pick))
                }
            }
            TakeoutImportState.Reading -> {
                Text(stringResource(R.string.takeout_reading))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is TakeoutImportState.Choose -> {
                Text(stringResource(R.string.takeout_choose))
                if (s.unreadable > 0) {
                    Text(
                        pluralStringResource(R.plurals.takeout_unreadable, s.unreadable, s.unreadable),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                s.choices.forEachIndexed { index, choice ->
                    ListChoiceCard(choice, onDestination = { viewModel.onDestination(index, it) })
                }
                if (s.plan.questions.isNotEmpty()) {
                    Text(stringResource(R.string.takeout_same_name_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.takeout_same_name_explain))
                    s.plan.questions.forEach { question ->
                        SameNameCard(question, onAnswer = { viewModel.onSameName(question.place.key, it) })
                    }
                }
                Summary(s.plan, R.string.takeout_summary_title)
                Button(onClick = viewModel::import, enabled = !s.plan.isEmpty, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.takeout_import))
                }
            }
            is TakeoutImportState.Importing -> {
                Text(stringResource(R.string.takeout_importing, s.done, s.total))
                LinearProgressIndicator(
                    progress = { if (s.total == 0) 0f else s.done.toFloat() / s.total },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is TakeoutImportState.Done -> {
                Text(stringResource(R.string.takeout_done))
                OutlinedButton(onClick = onDuplicates, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.duplicates_look))
                }
                Summary(s.plan, R.string.takeout_summary_done)
                OutlinedButton(onClick = viewModel::restart, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.takeout_again))
                }
            }
            TakeoutImportState.Failed -> {
                Text(stringResource(R.string.takeout_failed), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = viewModel::restart, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.takeout_again))
                }
            }
        }
    }
}

@Composable
private fun ListChoiceCard(choice: ListChoice, onDestination: (ListDestination) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(choice.list.name, style = MaterialTheme.typography.titleMedium)
            Text(
                pluralStringResource(R.plurals.takeout_places, choice.list.places.size, choice.list.places.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (choice.list.isTable && choice.list.skipped > 0) {
                Text(
                    pluralStringResource(R.plurals.takeout_rows_skipped, choice.list.skipped, choice.list.skipped),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            val options = listOf(
                ListDestination.TO_TRY to R.string.takeout_to_try,
                ListDestination.TRIED to R.string.takeout_tried,
                ListDestination.IGNORE to R.string.takeout_ignore,
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (destination, label) ->
                    SegmentedButton(
                        selected = choice.destination == destination,
                        onClick = { onDestination(destination) },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    ) { Text(stringResource(label), maxLines = 1) }
                }
            }
        }
    }
}

/** Un lieu de la liste et une fiche du carnet, de même nom : les mêmes ? Le lien Maps aide à trancher. */
@Composable
private fun SameNameCard(question: SameNameQuestion, onAnswer: (Boolean) -> Unit) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(question.place.name, style = MaterialTheme.typography.titleMedium)
            question.place.fields?.let { it.address.ifEmpty { it.district } }?.takeIf { it.isNotEmpty() }?.let {
                Text(stringResource(R.string.takeout_same_name_file, it), style = MaterialTheme.typography.bodySmall)
            }
            val address = question.existing.address
            Text(
                if (address.isEmpty()) {
                    stringResource(R.string.takeout_same_name_no_address)
                } else {
                    stringResource(R.string.takeout_same_name_address, address)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val options = listOf(true to R.string.takeout_same_name_same, false to R.string.takeout_same_name_other)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { i, (same, label) ->
                    SegmentedButton(
                        selected = question.same == same,
                        onClick = { onAnswer(same) },
                        shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    ) { Text(stringResource(label), maxLines = 1) }
                }
            }
            if (question.place.url.isNotEmpty()) {
                TextButton(
                    onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, question.place.url.toUri())) } },
                ) { Text(stringResource(R.string.takeout_same_name_open)) }
            }
        }
    }
}

@Composable
private fun Summary(plan: TakeoutImportPlan, @StringRes title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
    if (plan.isEmpty && plan.alreadyPresent == 0 && plan.discarded == 0) {
        Text(stringResource(R.string.takeout_nothing_to_do))
        return
    }
    val lines = buildList {
        if (plan.newToTry > 0) add(pluralStringResource(R.plurals.takeout_new_to_try, plan.newToTry, plan.newToTry))
        if (plan.newTried > 0) add(pluralStringResource(R.plurals.takeout_new_tried, plan.newTried, plan.newTried))
        if (plan.toMarkTried.isNotEmpty()) {
            add(pluralStringResource(R.plurals.takeout_mark_tried, plan.toMarkTried.size, plan.toMarkTried.size))
        }
        if (plan.alreadyPresent > 0) add(pluralStringResource(R.plurals.takeout_already, plan.alreadyPresent, plan.alreadyPresent))
        if (plan.discarded > 0) add(pluralStringResource(R.plurals.takeout_discarded, plan.discarded, plan.discarded))
    }
    lines.forEach { Text("• $it") }
    if (plan.isEmpty) Text(stringResource(R.string.takeout_nothing_to_do))
    if (plan.toCreate.any { it.place.fields == null }) {
        Text(
            stringResource(R.string.takeout_no_address),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
