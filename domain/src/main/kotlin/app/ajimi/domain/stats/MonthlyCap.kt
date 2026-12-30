package app.ajimi.domain.stats

import app.ajimi.domain.visit.Money
import java.time.YearMonth

/** Le plafond du mois (AJI-162) face aux additions déjà saisies. */
data class MonthlyCap(val month: YearMonth, val capCents: Long, val spentCents: Long) {
    /** Négatif une fois le plafond dépassé. */
    val leftCents: Long get() = capCents - spentCents
    val isOver: Boolean get() = leftCents < 0

    /** La part du plafond déjà dépensée, de 0 à 1. */
    val used: Float get() = (spentCents.toFloat() / capCents).coerceIn(0f, 1f)

    companion object {
        val bounds = 1..Money.MAX_CENTS

        fun of(month: YearMonth, capCents: Long?, spentCents: Long): MonthlyCap? =
            capCents?.takeIf { it in bounds }?.let { MonthlyCap(month, it, spentCents) }
    }
}
