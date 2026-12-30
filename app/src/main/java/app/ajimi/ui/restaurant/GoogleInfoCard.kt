package app.ajimi.ui.restaurant

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import app.ajimi.R
import app.ajimi.data.places.GoogleInfo
import app.ajimi.data.places.GoogleInfoProblem
import app.ajimi.data.places.PlaceInfo
import app.ajimi.domain.restaurant.PhoneNumber
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.spokenPrice

/**
 * Le bloc « Selon Google » (AJI-106) : affiché tel que Google le donne, jamais enregistré, jamais sur la carte.
 * Sans clé ou sans Place ID, il n'apparaît pas.
 * @param showName pour une fiche qui n'a pas encore de nom (AJI-171).
 */
@Composable
internal fun GoogleInfoCard(state: GoogleInfo, showName: Boolean = false) {
    if (state == GoogleInfo.Hidden) return
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.google_info_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                GoogleMapsAttribution()
            }
            when (state) {
                GoogleInfo.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                GoogleInfo.Gone -> Muted(stringResource(R.string.google_info_gone))
                is GoogleInfo.Failed -> Muted(stringResource(state.reason.message()))
                is GoogleInfo.Loaded -> {
                    if (showName && state.info.name.isNotEmpty()) Text(state.info.name, style = MaterialTheme.typography.titleMedium)
                    PlaceDetails(state.info)
                }
                GoogleInfo.Hidden -> Unit
            }
        }
    }
}

private fun GoogleInfoProblem.message(): Int = when (this) {
    GoogleInfoProblem.OFFLINE -> R.string.google_info_offline
    GoogleInfoProblem.QUOTA -> R.string.google_info_quota
    GoogleInfoProblem.KEY -> R.string.google_info_key
}

/** L'attribution texte que Google exige sans son logo : « Google Maps », Roboto normal, gris ou blanc, 12 à 16 sp. */
@Composable
private fun GoogleMapsAttribution() {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Text(
        "Google Maps",
        style = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            color = if (dark) Color.White else Color(0xFF5E5E5E),
        ),
        maxLines = 1,
        overflow = TextOverflow.Clip,
    )
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PlaceDetails(info: PlaceInfo) {
    val context = LocalContext.current
    fun open(intent: Intent, error: Int) {
        runCatching { context.startActivity(intent) }.onFailure { Toast.makeText(context, error, Toast.LENGTH_SHORT).show() }
    }
    if (info.closed) Text(stringResource(R.string.google_info_closed), color = MaterialTheme.colorScheme.error)
    val rating = info.rating?.let { rating ->
        val count = pluralStringResource(R.plurals.google_info_reviews, info.ratingCount, info.ratingCount)
        "★ " + String.format(AppLanguage.locale, "%.1f", rating) + " ($count)"
    }
    val type = info.type.takeIf { it.isNotEmpty() }
    val summary = listOfNotNull(type, info.priceLevel?.let { "€".repeat(it) }, rating).joinToString(" · ")
    val spoken = listOfNotNull(type, info.priceLevel?.let { spokenPrice(it) }, rating).joinToString(", ")
    if (summary.isNotEmpty()) {
        Text(summary, Modifier.semantics { contentDescription = spoken }, style = MaterialTheme.typography.bodyMedium)
    }
    if (info.address.isNotEmpty()) Text(info.address, style = MaterialTheme.typography.bodyMedium)
    if (info.hours.isNotEmpty()) {
        Column {
            info.hours.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    val number = PhoneNumber.dial(info.phone)
    val website = info.website.takeIf { SharedLink.isSafeUrl(it) }
    val maps = info.mapsUrl.takeIf { SharedLink.isSafeUrl(it) }
    if (number != null) {
        TextButton(onClick = { open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), R.string.restaurant_call_no_app) }) {
            Text(info.phone)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (website != null) {
            TextButton(onClick = { open(Intent(Intent.ACTION_VIEW, website.toUri()), R.string.restaurant_link_no_app) }) {
                Text(stringResource(R.string.google_info_website))
            }
        }
        if (maps != null) {
            TextButton(onClick = { open(Intent(Intent.ACTION_VIEW, maps.toUri()), R.string.restaurant_link_no_app) }) {
                Text(stringResource(R.string.google_info_open_maps))
            }
        }
    }
}
