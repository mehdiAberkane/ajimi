package app.ajimi.ui.restaurant

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.ajimi.R
import app.ajimi.domain.visit.Money
import app.ajimi.ui.components.CameraCapture

/** Sous le prix : lire le total sur une photo du ticket, et choisir un autre montant lu si ce n'est pas le bon. */
@Composable
fun ReceiptPrice(receipt: ReceiptState, onPhoto: (Uri, () -> Unit) -> Unit, onAmount: (Long) -> Unit) {
    val context = LocalContext.current
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onPhoto(uri) {}
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val uri = cameraUri
        if (taken && uri != null) onPhoto(uri.toUri()) { CameraCapture.clear(context) } else CameraCapture.clear(context)
    }
    val reading = receipt == ReceiptState.Reading

    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                enabled = !reading,
                onClick = {
                    val uri = CameraCapture.newUri(context)
                    cameraUri = uri.toString()
                    camera.launch(uri)
                },
            ) { Text(stringResource(R.string.receipt_camera)) }
            TextButton(
                enabled = !reading,
                onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) { Text(stringResource(R.string.receipt_gallery)) }
        }
        val message = when (receipt) {
            ReceiptState.None -> null
            ReceiptState.Reading -> R.string.receipt_reading
            ReceiptState.Unreadable -> R.string.photo_unreadable
            is ReceiptState.Read -> when {
                receipt.reading.totalCents != null -> R.string.receipt_found
                receipt.reading.others.isNotEmpty() -> R.string.receipt_choose
                else -> R.string.receipt_nothing
            }
        }
        if (message != null) {
            Text(
                stringResource(message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (receipt is ReceiptState.Read && receipt.reading.others.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOfNotNull(receipt.reading.totalCents) + receipt.reading.others).forEach { cents ->
                    SuggestionChip(onClick = { onAmount(cents) }, label = { Text(Money.format(cents)) })
                }
            }
        }
    }
}
