package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.visit.VisitError
import app.ajimi.domain.visit.VisitForm
import app.ajimi.ui.components.ConfirmLeave
import app.ajimi.ui.components.CriteriaScores
import app.ajimi.ui.components.LongForm
import app.ajimi.ui.components.PeoplePicker
import app.ajimi.ui.components.ScoreRow
import app.ajimi.ui.components.rememberFieldFocus

@Composable
fun VisitEditScreen(onSaved: () -> Unit, viewModel: VisitEditViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val knownPeople by viewModel.knownPeople.collectAsStateWithLifecycle()
    val wishes by viewModel.wishes.collectAsStateWithLifecycle()
    if (!state.loaded) return
    ConfirmLeave(viewModel.changed, onLeave = onSaved)

    val focus = rememberFieldFocus<VisitError>()

    LongForm(
        saveLabel = stringResource(if (state.inProgress) R.string.visit_finish else R.string.save),
        onSave = { viewModel.save(onSaved, onInvalid = focus::show) },
        busy = state.busy,
        failed = state.failed,
        spacing = 12.dp,
    ) {
        DishWishReminder(wishes)
        VisitDateField(
            day = state.draft.dateEpochDay,
            year = state.draft.year,
            onChange = { day, year -> viewModel.edit { it.copy(dateEpochDay = day, year = year) } },
            modifier = focus.on(VisitError.FUTURE_DATE),
        )
        if (VisitError.FUTURE_DATE in state.errors) {
            Text(stringResource(R.string.visit_future), color = MaterialTheme.colorScheme.error)
        }

        PeoplePicker(
            selected = state.people,
            query = state.peopleQuery,
            known = knownPeople,
            onQuery = viewModel::peopleQuery,
            onAdd = viewModel::addPerson,
            onRemove = viewModel::removePerson,
        )

        OutlinedTextField(
            value = state.draft.price,
            onValueChange = { v -> viewModel.edit { it.copy(price = v.take(20)) } },
            label = {
                val currency = state.draft.currency
                Text(if (currency.isEmpty()) stringResource(R.string.visit_price) else stringResource(R.string.visit_price_in, currency))
            },
            supportingText = {
                Text(
                    stringResource(
                        if (VisitError.INVALID_PRICE in
                            state.errors
                        ) {
                            R.string.visit_price_error
                        } else {
                            R.string.visit_price_help
                        },
                    ),
                )
            },
            isError = VisitError.INVALID_PRICE in state.errors,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = focus.on(VisitError.INVALID_PRICE).fillMaxWidth(),
        )
        VisitCurrency(
            state.draft,
            rateError = VisitError.INVALID_RATE in state.errors,
            onCurrency = viewModel::currency,
            onRate = { v -> viewModel.edit { it.copy(rate = v) } },
            modifier = focus.on(VisitError.INVALID_RATE),
        )
        ReceiptPrice(state.receipt, onPhoto = viewModel::readReceipt, onAmount = viewModel::price)
        VisitBill(state, onInviter = viewModel::inviter, onParty = viewModel::party)
        OutlinedTextField(
            value = state.draft.opinion,
            onValueChange = { v -> viewModel.edit { it.copy(opinion = v.take(VisitForm.OPINION_MAX + 20)) } },
            label = { Text(stringResource(R.string.opinion_mine)) },
            supportingText = {
                val tooLong = VisitError.OPINION_TOO_LONG in state.errors
                Text(if (tooLong) stringResource(R.string.field_too_long, VisitForm.OPINION_MAX) else stringResource(R.string.opinion_help))
            },
            isError = VisitError.OPINION_TOO_LONG in state.errors,
            minLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = focus.on(VisitError.OPINION_TOO_LONG).fillMaxWidth(),
        )
        if (state.hasComment) {
            OutlinedTextField(
                value = state.draft.comment,
                onValueChange = { v -> viewModel.edit { it.copy(comment = v.take(VisitForm.COMMENT_MAX + 20)) } },
                label = { Text(stringResource(R.string.visit_comment_shared)) },
                isError = VisitError.TOO_LONG in state.errors,
                supportingText = if (VisitError.TOO_LONG in state.errors) {
                    { Text(stringResource(R.string.field_too_long, VisitForm.COMMENT_MAX)) }
                } else {
                    null
                },
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = focus.on(VisitError.TOO_LONG).fillMaxWidth(),
            )
        }

        if (viewModel.isNew) {
            Text(stringResource(R.string.your_score), style = MaterialTheme.typography.labelLarge)
            ScoreRow(stringResource(R.string.your_score), selected = state.score, onSelect = viewModel::score)
            CriteriaScores(mine = state.criteria, onScore = viewModel::score)
            Text(
                stringResource(R.string.visit_score_later),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // À table, on peut garder la visite « en cours » et la compléter plus tard, depuis n'importe quel téléphone (AJI-99).
        val canStayOpen = viewModel.isNew || state.inProgress
        if (canStayOpen) {
            OutlinedButton(onClick = {
                viewModel.save(onSaved, inProgress = true, onInvalid = focus::show)
            }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.inProgress) R.string.visit_keep_open else R.string.visit_save_open))
            }
            Text(
                stringResource(R.string.visit_open_explain),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
