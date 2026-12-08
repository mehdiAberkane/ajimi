package app.ajimi.ui.restaurant

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Un jour (epoch day) dans la langue du téléphone : « 8 déc. 2026 ». */
fun formatDay(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

fun today(): Long = LocalDate.now().toEpochDay()

/** Le sélecteur de date de Material travaille en millisecondes UTC à minuit. */
fun epochDayToUtcMillis(epochDay: Long): Long = LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun utcMillisToEpochDay(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()

