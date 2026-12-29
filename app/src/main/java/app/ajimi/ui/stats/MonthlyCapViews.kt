package app.ajimi.ui.stats

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import app.ajimi.R
import app.ajimi.domain.stats.MonthlyCap
import app.ajimi.domain.visit.Money
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.Shown
import java.time.format.DateTimeFormatter

/** « Il reste 85 € en décembre », ou « Plafond de décembre dépassé de 12 € ». */
internal fun capText(context: Context, cap: MonthlyCap): String {
    val month = cap.month.format(DateTimeFormatter.ofPattern("LLLL", AppLanguage.locale))
    return if (cap.isOver) {
        context.getString(R.string.cap_over, Shown.money(-cap.leftCents), month)
    } else {
        context.getString(R.string.cap_left, Shown.money(cap.leftCents), month)
    }
}

/** Le plafond du mois dans « Budget resto » (AJI-162) : ce qu'il reste, et de quoi le changer. */
@Composable
internal fun MonthlyCapLine(cap: MonthlyCap?, onChange: (Long?) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    if (cap != null) {
        val color = if (cap.isOver) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        Text(capText(LocalContext.current, cap), style = MaterialTheme.typography.titleSmall, color = color)
        // Le texte au-dessus dit déjà tout au lecteur d'écran.
        LinearProgressIndicator({ cap.used }, Modifier.fillMaxWidth().clearAndSetSemantics {}, color = color)
        Text(
            stringResource(R.string.cap_of, Shown.money(cap.spentCents), Shown.money(cap.capCents)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    TextButton(onClick = { editing = true }) { Text(stringResource(if (cap == null) R.string.cap_set else R.string.cap_change)) }
    if (editing) {
        CapDialog(
            cap?.capCents,
            onSave = {
                editing = false
                onChange(it)
            },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun CapDialog(initial: Long?, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(Shown.moneyInput(initial)) }
    // Zéro n'est pas un plafond ; vide l'enlève.
    val parsed = Money.parse(text)?.takeIf { it.cents != 0L }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cap_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_INPUT) },
                label = { Text(stringResource(R.string.cap_label)) },
                isError = parsed == null,
                supportingText = { Text(stringResource(if (parsed == null) R.string.visit_price_error else R.string.cap_help)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let { onSave(it.cents) } }, enabled = parsed != null) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private const val MAX_INPUT = 12
