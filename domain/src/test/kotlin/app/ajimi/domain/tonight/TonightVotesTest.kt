package app.ajimi.domain.tonight

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TonightVotesTest {
    private val friday = LocalDate.of(2026, 12, 18)

    @Test
    fun `an evening lasts until 6 in the morning`() {
        val evening = friday.toEpochDay()
        assertEquals(evening, TonightVotes.evening(friday.atTime(19, 30)))
        assertEquals(evening, TonightVotes.evening(friday.plusDays(1).atTime(1, 15)))
        assertEquals(evening + 1, TonightVotes.evening(friday.plusDays(1).atTime(6, 0)))
        assertEquals(evening - 1, TonightVotes.evening(LocalDateTime.of(friday, java.time.LocalTime.of(5, 59))))
    }

    @Test
    fun `each member picks at most three, and can take one back`() {
        var picks = emptyList<String>()
        listOf("a", "b", "c").forEach { picks = TonightVotes.toggle(picks, it)!! }
        assertNull(TonightVotes.toggle(picks, "d"), "pas de quatrième choix")
        assertEquals(listOf("a", "c"), TonightVotes.toggle(picks, "b"))
        assertEquals("vote:${friday.toEpochDay()}:m1", TonightVotes.idFor(friday.toEpochDay(), "m1"))
    }

    @Test
    fun `common choices come first, with my own vote first among the voters`() {
        val tally = TonightVotes.tally(
            listOf(Vote("dana", listOf("lu", "ko", "za")), Vote("me", listOf("ki", "lu", "lu"))),
            me = "me",
        )
        assertEquals("lu", tally.first().restaurantId)
        assertTrue(tally.first().common)
        assertEquals(listOf("me", "dana"), tally.first().voters)
        assertEquals(setOf("ki", "ko", "za"), tally.drop(1).map { it.restaurantId }.toSet())
        assertFalse(tally.drop(1).any { it.common })
    }

    @Test
    fun `a received vote with too many choices keeps only the first three`() {
        val tally = TonightVotes.tally(listOf(Vote("dana", listOf("a", "b", "c", "d", "e"))), me = null)
        assertEquals(listOf("a", "b", "c"), tally.map { it.restaurantId })
    }
}
