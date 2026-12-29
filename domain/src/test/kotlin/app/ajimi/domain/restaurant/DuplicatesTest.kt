package app.ajimi.domain.restaurant

import app.ajimi.domain.geo.MapsLinkPosition
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Des restos inventés ; les liens portent de vraies cases géographiques, sans lieu réel. */
class DuplicatesTest {
    private fun maps(cid: Int, cell: String = "47e66e2964e34e2d") = "https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x$cell:0x$cid"

    private fun card(id: String, name: String, url: String = "", lat: Double? = null, lon: Double? = null, placeId: String = "") =
        DuplicateCandidate(id, name, url, placeId, lat, lon)

    private fun reasons(vararg cards: DuplicateCandidate, dismissed: Set<String> = emptySet()) =
        Duplicates.find(cards.toList(), dismissed).map { it.key to it.reason }

    @Test
    fun `the same Google place is found whatever the names`() {
        val expected = listOf("a|b" to DuplicateReason.SAME_PLACE)
        assertEquals(expected, reasons(card("b", "Chez Lu", maps(11)), card("a", "Lu et Compagnie", maps(11))))
        assertEquals(expected, reasons(card("a", "Chez Lu", placeId = "P1"), card("b", "Autre", placeId = "P1")))
    }

    @Test
    fun `two Google places with the same name are two places`() {
        assertEquals(emptyList(), reasons(card("a", "Big Lulu", maps(11)), card("b", "Big Lulu", maps(12))))
        assertEquals(emptyList(), reasons(card("a", "Big Lulu", placeId = "P1"), card("b", "Big Lulu", placeId = "P2")))
    }

    @Test
    fun `the same name counts nearby, accents and case aside`() {
        val a = card("a", "Gyōza Bar", lat = 48.8600, lon = 2.3500)
        assertEquals(listOf("a|b" to DuplicateReason.SAME_NAME_NEARBY), reasons(a, card("b", "GYOZA bar", lat = 48.8605, lon = 2.3500)))
        assertEquals(emptyList(), reasons(a, card("b", "Gyoza bar", lat = 48.8700, lon = 2.3500)), "à 1 km, deux adresses exactes")
        assertEquals(emptyList(), reasons(a, card("b", "Gyoza bar", lat = 45.7600, lon = 4.8400)), "dans une autre ville")
    }

    @Test
    fun `a position read from a link is allowed to be a few kilometres off`() {
        val imported = card("a", "Takara", maps(11))
        val at = MapsLinkPosition.of(imported.sourceUrl)!!
        val near = card("b", "Takara", lat = at.latitude + 0.03, lon = at.longitude)
        val far = card("b", "Takara", lat = at.latitude + 0.1, lon = at.longitude)
        assertEquals(listOf("a|b" to DuplicateReason.SAME_NAME_NEARBY), reasons(imported, near))
        assertEquals(emptyList(), reasons(imported, far))
    }

    @Test
    fun `without a position the same name is only a maybe, listed last`() {
        val pairs = reasons(card("a", "Takara"), card("b", "Takara"), card("c", "Chez Lu", maps(11)), card("d", "Lu", maps(11)))
        assertEquals(listOf("c|d" to DuplicateReason.SAME_PLACE, "a|b" to DuplicateReason.SAME_NAME), pairs)
    }

    @Test
    fun `a close name needs to be next door and to mean something`() {
        val takara = card("a", "Takara", lat = 48.86000, lon = 2.35000)
        val close = listOf("a|b" to DuplicateReason.CLOSE_NAME_NEARBY)
        assertEquals(close, reasons(takara, card("b", "Restaurant Takara", lat = 48.86050, lon = 2.35000)))
        assertEquals(emptyList(), reasons(takara, card("b", "Restaurant Takara", lat = 48.86300, lon = 2.35000)), "à 300 m")
        assertEquals(emptyList(), reasons(takara, card("b", "Restaurant Takara")), "sans position")
        assertEquals(emptyList(), reasons(takara, card("b", "Takumi", lat = 48.86000, lon = 2.35000)))
        val cafe = card("a", "Le Café", lat = 48.86, lon = 2.35)
        assertEquals(emptyList(), reasons(cafe, card("b", "Le Café du Coin", lat = 48.86, lon = 2.35)), "des mots courants")
    }

    @Test
    fun `a dismissed pair does not come back`() {
        assertEquals(emptyList(), reasons(card("a", "Takara"), card("b", "Takara"), dismissed = setOf("a|b")))
        val left = reasons(card("a", "Takara"), card("b", "Takara"), card("c", "Takara"), dismissed = setOf("a|b"))
        assertEquals(setOf("a|c", "b|c"), left.map { it.first }.toSet())
    }

    @Test
    fun `a card being typed is compared to the notebook, the surest first`() {
        val short = "https://maps.app.goo.gl/AbCdEf"
        val others = listOf(card("a", "Takara", lat = 48.86, lon = 2.35), card("b", "Autre", short), card("c", "Takara"))
        fun like(new: DuplicateCandidate) = Duplicates.like(new, others)?.let { (other, why) -> other.id to why }
        assertEquals("b" to DuplicateReason.SAME_PLACE, like(card("", "Takara", short)))
        assertEquals("a" to DuplicateReason.SAME_NAME_NEARBY, like(card("", "takara", lat = 48.86, lon = 2.35)))
        assertEquals(null, Duplicates.like(card("", "Takara", lat = 45.76, lon = 4.84), others.take(1)), "même enseigne, autre ville")
        assertEquals(null, like(card("", "")))
    }

    @Test
    fun `an unnamed card has no duplicates, and a pair knows its cards`() {
        assertEquals(emptyList(), reasons(card("a", ""), card("b", "")))
        val pair = DuplicatePair("a", "b", DuplicateReason.SAME_NAME)
        assertTrue(pair.concerns("a") && pair.concerns("b") && !pair.concerns("c"))
    }
}
