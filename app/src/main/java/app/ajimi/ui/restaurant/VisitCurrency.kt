package app.ajimi.ui.restaurant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.ajimi.R
import app.ajimi.domain.visit.Foreign
import app.ajimi.domain.visit.VisitDraft
import app.ajimi.domain.visit.VisitForm
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.Shown
import java.text.Collator
import java.util.Currency

/** « Yen japonais (JPY) », dans la langue de l'app. */
internal fun currencyName(code: String): String {
    val name = runCatching { Currency.getInstance(code).getDisplayName(AppLanguage.locale) }.getOrNull() ?: return code
    return "${name.replaceFirstChar { it.titlecase(AppLanguage.locale) }} ($code)"
}

/** La devise du prix et son taux (AJI-161). Aucun taux n'est cherché sur le réseau : c'est celui de la dernière visite, ou tapé. */
@Composable
internal fun VisitCurrency(
    draft: VisitDraft,
    rateError: Boolean,
    onCurrency: (String) -> Unit,
    onRate: (String) -> Unit,
    modifier: Modifier,
) {
    var choosing by remember { mutableStateOf(false) }
    Column {
        Box {
            val current = if (draft.currency.isEmpty()) stringResource(R.string.currency_other) else currencyName(draft.currency)
            TextButton(onClick = { choosing = true }) { Text(current) }
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                val names = remember {
                    val order = Collator.getInstance(AppLanguage.locale)
                    (listOf("EUR") + Foreign.CURRENCIES.sortedWith { a, b -> order.compare(currencyName(a), currencyName(b)) })
                        .map { it to currencyName(it) }
                }
                names.forEach { (code, name) ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = {
                            choosing = false
                            onCurrency(if (code == "EUR") "" else code)
                        },
                    )
                }
            }
        }
        if (draft.currency.isEmpty()) return@Column
        OutlinedTextField(
            value = draft.rate,
            onValueChange = { onRate(it.take(RATE_MAX)) },
            label = { Text(stringResource(R.string.currency_rate, draft.currency)) },
            isError = rateError,
            supportingText = { Text(stringResource(if (rateError) R.string.currency_rate_error else R.string.currency_rate_help)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = modifier.fillMaxWidth(),
        )
        VisitForm.euroCents(draft)?.let {
            Text(stringResource(R.string.currency_euros, Shown.money(it)), color = MaterialTheme.colorScheme.primary)
        }
    }
}

private const val RATE_MAX = 16
