package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class PlaceContactTest {

    @Test
    fun `the status is part of the journal format, and an unknown one counts as open`() {
        assertEquals(listOf("", "works", "closed"), PlaceStatus.entries.map { it.wire })
        assertEquals(PlaceStatus.CLOSED, PlaceStatus.of("closed"))
        assertEquals(PlaceStatus.OPEN, PlaceStatus.of("moved"))
        assertEquals(listOf(PlaceStatus.OPEN), PlaceStatus.entries.filter { it.isAvailable })
    }

    @Test
    fun `a number is dialled without its punctuation`() {
        assertEquals("0199000000", PhoneNumber.dial(" 01 99 00 00 00 "))
        assertEquals("+33199000000", PhoneNumber.dial("+33 (0)1.99.00.00-00"))
        assertEquals("+33199000000", PhoneNumber.first("appeler; +33 1 99 00 00 00; +33 6 39 98 00 00").let(PhoneNumber::dial))
        assertEquals("", PhoneNumber.first("sur place"))
    }

    @Test
    fun `service codes, words and endless numbers are not dialled`() {
        listOf("", "*21*0199000000#", "#31#", "tel:0199000000", "01 99 00 00 00 p2", "12", "1".repeat(16), "+").forEach {
            assertNull(PhoneNumber.dial(it), it)
        }
    }

    private fun validate(draft: RestaurantDraft) = RestaurantForm.validate(draft.copy(name = "A"))

    @Test
    fun `the form keeps a good phone and booking link and refuses bad ones`() {
        val good = assertIs<RestaurantForm.Result.Valid>(
            validate(RestaurantDraft(status = PlaceStatus.WORKS, phone = " 01 99 00 00 00 ", bookingUrl = " https://exemple.fr/table ")),
        ).fields
        assertEquals(PlaceStatus.WORKS, good.status)
        assertEquals("01 99 00 00 00", good.phone)
        assertEquals("https://exemple.fr/table", good.bookingUrl)

        assertEquals(
            setOf(RestaurantError.INVALID_PHONE, RestaurantError.INVALID_BOOKING),
            assertIs<RestaurantForm.Result.Invalid>(validate(RestaurantDraft(phone = "*21#", bookingUrl = "javascript:alert(1)"))).errors,
        )
        assertIs<RestaurantForm.Result.Valid>(validate(RestaurantDraft()))
    }
}
