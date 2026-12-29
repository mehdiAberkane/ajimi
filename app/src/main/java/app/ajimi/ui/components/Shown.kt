package app.ajimi.ui.components

import android.content.Context
import android.text.format.DateFormat
import app.ajimi.domain.geo.Nearby
import app.ajimi.domain.restaurant.Ranking
import app.ajimi.domain.visit.Foreign
import app.ajimi.domain.visit.Money
import java.text.NumberFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

/**
 * La langue des textes de l'app (AJI-137) : anglais ou français, la seule à utiliser pour une date, un jour ou un nombre.
 * Android a déjà choisi, dans la liste du téléphone, la première que l'app connaît. Une autre langue donne le français,
 * comme `res/values` : `app_language` dit la même chose que cet objet.
 */
object AppLanguage {
    private const val ENGLISH = "en"
    private val known = setOf(ENGLISH, "fr")

    /** Avec le pays du téléphone, quand c'est sa langue : « 28 Dec 2026 » ou « Dec 28, 2026 ». */
    val locale: Locale get() = Locale.getDefault().takeIf { it.language in known } ?: Locale.FRANCE

    /** « fr » ou « en ». */
    val tag: String get() = locale.language

    /** Le domaine écrit les nombres à la française. */
    internal fun decimal(text: String): String = if (tag == ENGLISH) text.replace(',', '.') else text
}

/** Les nombres et les heures tels qu'on les montre. */
object Shown {
    /** « 7,5 », ou « 7.5 » en anglais. */
    fun score(average: Double): String = AppLanguage.decimal(Ranking.format(average))

    /** « 38,50 € », ou « 38.50 € » en anglais. */
    fun money(cents: Long): String = AppLanguage.decimal(Money.format(cents))

    /** « 12 000 JPY » ou « ¥12,000 » : le montant payé sur place (AJI-161), sans centimes s'il n'y en a pas. */
    fun local(foreign: Foreign): String {
        val decimals = if (foreign.localCents % 100 == 0L) 0 else 2
        return NumberFormat.getCurrencyInstance(AppLanguage.locale).apply {
            runCatching { currency = Currency.getInstance(foreign.currency) }
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }.format(foreign.localCents / 100.0)
    }

    /** Pour pré-remplir le champ : les deux écritures y sont comprises. */
    fun moneyInput(cents: Long?): String = AppLanguage.decimal(Money.input(cents))

    fun rateInput(perEuro: Double): String = AppLanguage.decimal(Foreign.rateInput(perEuro))

    fun distance(km: Double, approximate: Boolean): String = AppLanguage.decimal(Nearby.label(km, approximate))

    /** Sur 12 ou 24 heures, selon le réglage du téléphone. */
    fun time(context: Context, time: LocalTime): String {
        val skeleton = if (DateFormat.is24HourFormat(context)) "Hm" else "hma"
        return time.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(AppLanguage.locale, skeleton), AppLanguage.locale))
    }

    /** Date et heure, dans la langue de l'app. */
    val moment: DateTimeFormatter
        get() = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(AppLanguage.locale)

    val day: DateTimeFormatter get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(AppLanguage.locale)
}
