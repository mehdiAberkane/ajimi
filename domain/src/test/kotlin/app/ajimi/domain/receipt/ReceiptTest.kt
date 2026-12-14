package app.ajimi.domain.receipt

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReceiptTest {

    /** Un ticket inventé : chaque ligne donne ses colonnes, lues séparément comme le fait l'OCR. */
    private fun ticket(vararg rows: List<String>, angle: Float = 0f): List<ReceiptText> {
        val rad = Math.toRadians(angle.toDouble())
        return rows.flatMapIndexed { r, columns ->
            columns.mapIndexed { c, text ->
                val x = 100.0 + c * 300
                val y = 100.0 + r * 40
                ReceiptText(text, (x * cos(rad) - y * sin(rad)).toFloat(), (x * sin(rad) + y * cos(rad)).toFloat(), 24f, angle)
            }
        }.shuffled(kotlin.random.Random(1))
    }

    private fun total(vararg rows: List<String>) = Receipt.read(ticket(*rows)).totalCents

    private val usual = arrayOf(
        listOf("CHEZ TEST"),
        listOf("Tél : 01.42.00.00.00"),
        listOf("14.12.2026  20:15"),
        listOf("2 Ramen miso", "27,00"),
        listOf("1 Gyoza", "6,50"),
        listOf("Sous-total", "33,50"),
        listOf("Total HT", "30,45"),
        listOf("TVA 10,00 %", "3,05"),
        listOf("TOTAL TTC", "33,50 €"),
        listOf("Espèces", "50,00"),
        listOf("Rendu", "16,50"),
    )

    @Test fun `le total TTC est trouvé, pas le billet donné`() {
        val reading = Receipt.read(ticket(*usual))
        assertEquals(33_50, reading.totalCents)
        assertEquals(listOf(50_00L, 30_45L, 27_00L, 16_50L, 6_50L), reading.others)
    }

    @Test fun `une photo de travers ou couchée se lit pareil`() {
        for (angle in listOf(-12f, 9f, 90f, 180f)) assertEquals(33_50, Receipt.read(ticket(*usual, angle = angle)).totalCents, "$angle°")
    }

    @Test fun `à payer l'emporte sur un total partiel`() =
        assertEquals(42_00, total(listOf("Total boissons", "60,00"), listOf("Net à payer", "42,00")))

    @Test fun `le montant peut être seul sous le mot`() {
        assertEquals(48_20, total(listOf("TOTAL"), listOf("48,20 EUR"), listOf("Merci")))
        assertNull(total(listOf("TOTAL"), listOf("Café", "2,20")))
    }

    @Test fun `un récapitulatif sur une ligne donne le TTC`() = assertEquals(22_00, total(listOf("HT 20,00", "TVA 2,00", "TTC 22,00")))

    @Test fun `un ticket de carte donne le montant débité`() =
        assertEquals(37_90, total(listOf("CARTE BANCAIRE"), listOf("MONTANT", "37,90 EUR")))

    @Test fun `les écritures courantes d'un montant`() {
        assertEquals(1_042_50, total(listOf("TOTAL", "1 042,50")))
        assertEquals(42_50, total(listOf("TOTAL", "42.50")))
        assertEquals(42_50, total(listOf("TOTAL", "42€50")))
        assertEquals(42_50, total(listOf("TOTAL", "42, 50 €")))
        assertEquals(42_50, total(listOf("TOTAL", "42,50 €")))
    }

    @Test fun `sans mot-clé on propose sans deviner`() {
        val reading = Receipt.read(ticket(listOf("Ramen", "13,50"), listOf("Thé", "3,00")))
        assertNull(reading.totalCents)
        assertEquals(listOf(13_50L, 3_00L), reading.others)
    }

    @Test fun `ni date, ni téléphone, ni taux, ni montant absurde`() = assertEquals(
        ReceiptReading(null, emptyList()),
        Receipt.read(
            ticket(
                listOf("14.12.26"),
                listOf("14.12. 2026 20:15"),
                listOf("14. 12. 26"),
                listOf("01.42.00.00.00"),
                listOf("TVA 5,50%"),
                listOf("0,00"),
                listOf("12345678,90"),
            ),
        ),
    )

    @Test fun `une photo sans texte`() = assertEquals(ReceiptReading(null, emptyList()), Receipt.read(emptyList()))
}
