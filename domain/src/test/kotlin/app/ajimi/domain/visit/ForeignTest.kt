package app.ajimi.domain.visit

import app.ajimi.domain.journal.FieldBounds
import java.util.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForeignTest {
    private val day = FieldBounds.FIRST_DAY

    private fun fields(price: String, currency: String, rate: String) =
        (VisitForm.validate(VisitDraft(day, price, currency = currency, rate = rate), day) as VisitForm.Result.Valid).fields

    private fun errors(price: String, currency: String, rate: String) =
        (VisitForm.validate(VisitDraft(day, price, currency = currency, rate = rate), day) as VisitForm.Result.Invalid).errors

    @Test
    fun `a dinner in yen keeps its amount, and counts in euros`() {
        val dinner = fields("12 000", "JPY", "160")
        assertEquals(75_00L, dinner.pricePaidCents)
        assertEquals(Foreign("JPY", 12_000_00, 160.0), dinner.foreign)
        assertEquals(21_28L, fields("20", "CHF", "0,94").pricePaidCents)
        assertEquals(1_000_00L, fields("30 000 000", "VND", "30000").pricePaidCents)
    }

    @Test
    fun `without a price or in euros, nothing foreign is kept`() {
        assertNull(fields("", "JPY", "").foreign)
        assertNull(fields("", "JPY", "").pricePaidCents)
        assertNull(fields("23,50", "", "160").foreign)
        assertEquals(23_50L, fields("23,50", "", "160").pricePaidCents)
    }

    @Test
    fun `a missing or absurd rate, or too large a bill, is refused`() {
        assertEquals(setOf(VisitError.INVALID_RATE), errors("12000", "JPY", ""))
        assertEquals(setOf(VisitError.INVALID_RATE), errors("12000", "JPY", "0"))
        assertEquals(setOf(VisitError.INVALID_PRICE), errors("beaucoup", "JPY", "160"))
        assertEquals(setOf(VisitError.INVALID_PRICE), errors("999999999", "JPY", "1"))
    }

    @Test
    fun `a rate reads back as typed, and every currency exists`() {
        for (text in listOf("160", "0,94", "164,512", "28000")) assertEquals(text, Foreign.rateInput(Foreign.parseRate(text)!!))
        assertTrue(Foreign.CURRENCIES.all { Foreign.codePattern.matches(it) && Currency.getInstance(it) != null })
        assertNull(Foreign.of("JPY", 100, null))
        assertNull(Foreign.of("", 100, 1.0))
    }
}
