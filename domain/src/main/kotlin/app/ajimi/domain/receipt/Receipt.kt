package app.ajimi.domain.receipt

import app.ajimi.domain.visit.Money
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Un bout de texte lu sur la photo : son centre, sa hauteur et son inclinaison (degrés, sens horaire). */
data class ReceiptText(val text: String, val x: Float, val y: Float, val height: Float, val angle: Float = 0f)

/** Ce qu'on a compris du ticket. [others] : les autres montants lus, du plus grand au plus petit. */
data class ReceiptReading(val totalCents: Long?, val others: List<Long>)

/**
 * Retrouve le total d'un ticket de caisse. Sur un ticket, le mot « TOTAL » et son montant sont loin l'un de
 * l'autre : on remet d'abord les bouts de texte en lignes, puis on cherche la ligne qui annonce le total.
 * Sans mot-clé, on ne devine pas (le plus grand montant est souvent le billet donné) : on propose.
 */
object Receipt {
    private const val MAX_OTHERS = 5

    // « 42,50 », « 42.50 », « 1 042,50 », « 42€50 » ; ni un taux (« 10,00 % »), ni une date, ni un téléphone.
    private val amount = Regex("""(?<![\d.,/:-])(?<![.,/:-] )(\d{1,3}(?: \d{3})+|\d{1,5}) ?[.,€] ?(\d{2})(?!\d| ?[.,/:-] ?\d| ?%)""")

    private val ignored = Regex("""\b(SOUS[ -]?TOTAL|SUB ?TOTAL|RENDU|REMISE|REDUCTION|POURBOIRE|PAR PERSONNE|PAR COUVERT)\b""")
    private val toPay = Regex("""\b(TTC|T\.T\.C|A PAYER|A REGLER|TOTAL DU|MONTANT DU|GRAND TOTAL|AMOUNT DUE)\b""")
    private val beforeTax = Regex("""\b(HT|H\.T|TVA|T\.V\.A|TAXES?|VAT)\b""")
    private val total = Regex("""\bTOTAL\b""")
    private val paid = Regex("""\b(MONTANT|CB|CARTE|VISA|MASTERCARD|DEBIT)\b""")

    fun read(texts: List<ReceiptText>): ReceiptReading {
        val rows = rows(texts).map { plain(it) }
        val amounts = rows.map(::amounts)
        var best: Pair<Int, Long>? = null
        rows.forEachIndexed { index, row ->
            val rank = rank(row) ?: return@forEachIndexed
            // Le montant est parfois seul sur la ligne d'en dessous, en plus gros.
            val found = amounts[index].maxOrNull()
                ?: amounts.getOrNull(index + 1)?.takeIf { isOnlyAmount(rows[index + 1]) }?.maxOrNull()
                ?: return@forEachIndexed
            val current = best
            if (current == null || rank > current.first || (rank == current.first && found > current.second)) best = rank to found
        }
        val totalCents = best?.second
        val others = amounts.flatten().distinct().filter { it != totalCents }.sortedDescending().take(MAX_OTHERS)
        return ReceiptReading(totalCents, others)
    }

    private fun rank(row: String): Int? = when {
        ignored.containsMatchIn(row) -> null
        toPay.containsMatchIn(row) -> 3
        beforeTax.containsMatchIn(row) -> null
        total.containsMatchIn(row) -> 2
        paid.containsMatchIn(row) -> 1
        else -> null
    }

    private fun amounts(row: String): List<Long> = amount.findAll(row).mapNotNull { match ->
        val euros = match.groupValues[1].replace(" ", "").toLong()
        (euros * 100 + match.groupValues[2].toLong()).takeIf { it in 1..Money.MAX_CENTS }
    }.toList()

    private fun isOnlyAmount(row: String) = amount.replace(row, "").none { it.isLetter() && it !in "EUR" }

    /** Les lignes du ticket, de haut en bas, une fois la photo redressée. */
    private fun rows(texts: List<ReceiptText>): List<String> {
        if (texts.isEmpty()) return emptyList()
        val tilt = Math.toRadians(-texts.map { it.angle }.sorted()[texts.size / 2].toDouble())
        val straight = texts.map {
            it.copy(
                x = (it.x * cos(tilt) - it.y * sin(tilt)).toFloat(),
                y = (it.x * sin(tilt) + it.y * cos(tilt)).toFloat(),
            )
        }.sortedBy { it.y }
        val rows = mutableListOf<MutableList<ReceiptText>>()
        for (piece in straight) {
            val last = rows.lastOrNull()?.last()
            if (last != null &&
                abs(piece.y - last.y) < minOf(piece.height, last.height) / 2
            ) {
                rows.last() += piece
            } else {
                rows += mutableListOf(piece)
            }
        }
        return rows.map { row -> row.sortedBy { it.x }.joinToString("  ") { it.text } }
    }

    /** En majuscules, sans accents, espaces insécables compris : « À payer » → « A PAYER ». */
    private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[\\u00A0\\u202F]"), " ")
        .uppercase()
}
