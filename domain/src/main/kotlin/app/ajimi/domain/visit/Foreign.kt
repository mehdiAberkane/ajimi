package app.ajimi.domain.visit

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Une addition payée dans une autre devise (AJI-161). [localCents] : le montant sur place, en centièmes, même pour une
 * devise sans centimes. [perEuro] : combien d'unités pour 1 €, tapé à la main. Le prix en euros de la visite en est tiré à
 * l'enregistrement : budget et statistiques, ici comme sur un téléphone pas encore à jour, ne voient que lui.
 */
data class Foreign(val currency: String, val localCents: Long, val perEuro: Double) {
    /** En centimes d'euro. */
    val euroCents: Long get() = Math.round(localCents / perEuro)

    companion object {
        const val MAX_LOCAL_CENTS = 1_000_000_000_00L
        val rates = 0.0001..10_000_000.0
        val codePattern = Regex("^([A-Z]{3})?$")

        /** Les devises proposées ; vide : l'euro. */
        val CURRENCIES = listOf(
            "AED", "ALL", "ARS", "AUD", "BRL", "CAD", "CHF", "CLP", "CNY", "COP", "CZK", "DKK", "EGP", "GBP", "GEL", "HKD", "HUF",
            "IDR", "ILS", "INR", "ISK", "JPY", "KRW", "LKR", "MAD", "MUR", "MXN", "MYR", "NOK", "NZD", "PEN", "PHP", "PLN", "RON",
            "RSD", "SEK", "SGD", "THB", "TND", "TRY", "TWD", "USD", "VND", "XAF", "XOF", "XPF", "ZAR",
        )

        private val amount = Regex("^(\\d{1,9})(?:[.,](\\d{1,2}))?$")
        private val rate = Regex("^\\d{1,8}(?:[.,]\\d{1,6})?$")

        /** « 12 000 » → centièmes ; `null` si ce n'est pas un montant. */
        fun parseAmount(text: String): Long? {
            val match = amount.matchEntire(text.replace(Regex("\\s"), "")) ?: return null
            return match.groupValues[1].toLong() * 100 + match.groupValues[2].padEnd(2, '0').toLong()
        }

        /** « 164,5 » → 164.5 ; `null` si ce n'est pas un taux utilisable. */
        fun parseRate(text: String): Double? = text.replace(Regex("\\s"), "").takeIf(rate::matches)
            ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in rates }

        /** Pour préremplir le champ : 164.5 → « 164,5 ». */
        fun rateInput(perEuro: Double): String =
            BigDecimal.valueOf(perEuro).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

        /** Ce qu'une visite en dit ; `null` si elle est en euros, ou si une valeur reçue manque. */
        fun of(currency: String, localCents: Long?, perEuro: Double?): Foreign? =
            if (currency.isEmpty() || localCents == null || perEuro == null ||
                perEuro !in rates
            ) {
                null
            } else {
                Foreign(currency, localCents, perEuro)
            }
    }
}
