package app.ajimi.ui.restaurant

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.ajimi.R
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.visit.VisitDate
import app.ajimi.ui.components.Shown
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Un jour (epoch day) dans la langue de l'app : « 8 déc. 2026 ». */
fun formatDay(epochDay: Long): String = FieldBounds.day(epochDay).format(Shown.day)

/** Quand a eu lieu une visite : « 8 déc. 2026 », « En 2026 » si on n'a que l'année, ou « Date inconnue ». */
@Composable
fun visitDay(epochDay: Long, year: Int?): String = when {
    VisitDate.isKnown(epochDay) -> formatDay(epochDay)
    year != null -> stringResource(R.string.visit_in_year, year.toString())
    else -> stringResource(R.string.visit_date_unknown)
}

/** Comme l'autre, hors d'un écran. */
fun visitDay(context: Context, epochDay: Long, year: Int?): String = when {
    VisitDate.isKnown(epochDay) -> formatDay(epochDay)
    year != null -> context.getString(R.string.visit_in_year, year.toString())
    else -> context.getString(R.string.visit_date_unknown)
}

fun today(): Long = LocalDate.now().toEpochDay()

/** Le sélecteur de date de Material travaille en millisecondes UTC à minuit. */
fun epochDayToUtcMillis(epochDay: Long): Long = FieldBounds.day(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun utcMillisToEpochDay(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
