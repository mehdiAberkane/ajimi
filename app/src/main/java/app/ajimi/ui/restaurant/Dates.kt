package app.ajimi.ui.restaurant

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

/** Comme [formatDay], avec « Date inconnue » pour une visite importée sans date. */
@Composable
fun visitDay(epochDay: Long): String = if (VisitDate.isKnown(epochDay)) formatDay(epochDay) else stringResource(R.string.visit_date_unknown)

fun today(): Long = LocalDate.now().toEpochDay()

/** Le sélecteur de date de Material travaille en millisecondes UTC à minuit. */
fun epochDayToUtcMillis(epochDay: Long): Long = FieldBounds.day(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun utcMillisToEpochDay(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
