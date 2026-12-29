package app.ajimi.ui.restaurant

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.ajimi.R
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.hours.Closures
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.restaurant.PhoneNumber
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.domain.restaurant.Tags
import app.ajimi.domain.visit.Criterion
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.CriteriaAverages
import app.ajimi.ui.components.Shown
import app.ajimi.ui.components.dietNames
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle

@Composable
internal fun RestaurantInfo(restaurant: RestaurantEntity, average: Double?, criteria: Map<Criterion, Double>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(restaurant.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (average != null) {
                Text(
                    stringResource(R.string.average_out_of_ten, Shown.score(average)),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        val closed = closedToday(restaurant.closures)
        (placeStatusLabel(restaurant.status)?.let { stringResource(it) } ?: closed)?.let {
            Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        }
        CriteriaAverages(criteria)
        // En travaux, on peut encore appeler pour connaître la réouverture.
        if (restaurant.status != PlaceStatus.CLOSED) ContactButtons(restaurant)
        Field(R.string.restaurant_address, restaurant.address)
        Field(R.string.restaurant_district, restaurant.district)
        Field(R.string.restaurant_cuisine, restaurant.cuisine)
        Field(R.string.restaurant_price, restaurant.priceLevel?.let(::priceLabel).orEmpty())
        HoursField(restaurant.openingHours, onHoliday = closed != null)
        val closures = Closures.upcoming(restaurant.closures, LocalDate.now()).map { closureLabel(it) }
        Field(R.string.closures_title, closures.joinToString("\n"))
        Field(R.string.restaurant_phone, restaurant.phone)
        Field(R.string.restaurant_tags, Tags.format(restaurant.tags))
        Field(R.string.restaurant_diets, dietNames(restaurant.diets))
        Field(R.string.restaurant_recommended_by, restaurant.recommendedBy)
        Field(R.string.restaurant_note, restaurant.note)
        if (restaurant.sourceUrl.isNotEmpty() && SharedLink.isSafeUrl(restaurant.sourceUrl)) {
            val context = LocalContext.current
            val label = if (SharedLink.isGoogleMaps(restaurant.sourceUrl)) R.string.restaurant_link_maps else R.string.restaurant_link_open
            // Le lien n'est ouvert (et donc la page téléchargée) que sur demande. Son adresse se lit dans « Modifier ».
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, restaurant.sourceUrl.toUri())) }
                    .onFailure { Toast.makeText(context, R.string.restaurant_link_no_app, Toast.LENGTH_SHORT).show() }
            }) { Text(stringResource(label)) }
        }
    }
}

/** Appeler ou réserver en un geste. Une fiche reçue est contrôlée ici aussi, avant d'ouvrir quoi que ce soit. */
@Composable
private fun ContactButtons(restaurant: RestaurantEntity) {
    val context = LocalContext.current
    val number = PhoneNumber.dial(restaurant.phone)
    val booking = restaurant.bookingUrl.takeIf { it.isNotEmpty() && SharedLink.isSafeUrl(it) }
    if (number == null && booking == null) return
    fun open(intent: Intent, error: Int) {
        runCatching { context.startActivity(intent) }
            .onFailure { Toast.makeText(context, error, Toast.LENGTH_SHORT).show() }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (number != null) {
            // ACTION_DIAL ouvre le clavier avec le numéro : c'est l'utilisateur qui lance l'appel.
            FilledTonalButton(
                onClick = { open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), R.string.restaurant_call_no_app) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.restaurant_call)) }
        }
        if (booking != null) {
            FilledTonalButton(
                onClick = { open(Intent(Intent.ACTION_VIEW, booking.toUri()), R.string.restaurant_link_no_app) },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.restaurant_book)) }
        }
    }
}

/** Les horaires jour par jour et « ouvert / fermé maintenant » ; un texte non reconnu est montré tel quel. */
@Composable
private fun HoursField(raw: String, onHoliday: Boolean) {
    if (raw.isBlank()) return
    val hours = remember(raw) { OpeningHours.parse(raw) }
    if (hours == null) {
        Field(R.string.restaurant_hours, raw)
        return
    }
    val open = !onHoliday && hours.isOpen(LocalDateTime.now())
    Column {
        Text(stringResource(R.string.restaurant_hours), style = MaterialTheme.typography.labelLarge)
        Text(
            stringResource(if (open) R.string.restaurant_open_now else R.string.restaurant_closed_now),
            color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
        val closed = stringResource(R.string.restaurant_closed_day)
        DayOfWeek.entries.forEach { day ->
            val ranges = hours.week[day].orEmpty()
            Row {
                Text(
                    day.getDisplayName(TextStyle.SHORT, AppLanguage.locale),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.width(56.dp),
                )
                Text(
                    if (ranges.isEmpty()) closed else ranges.joinToString(", ") { it.format().replace("-", " – ") },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ranges.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                )
            }
        }
    }
}

/** Un champ de la fiche, caché s'il est vide. */
@Composable
private fun Field(label: Int, value: String) {
    if (value.isEmpty()) return
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
