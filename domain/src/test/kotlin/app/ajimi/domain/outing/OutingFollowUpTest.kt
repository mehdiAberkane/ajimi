package app.ajimi.domain.outing

import kotlin.test.Test
import kotlin.test.assertEquals

class OutingFollowUpTest {
    private val today = 20_000L

    private fun ask(vararg outings: PastOuting, visits: Map<String, Long> = emptyMap(), asked: Map<String, Long> = emptyMap()) =
        OutingFollowUp.toAsk(outings.toList(), today, visits, asked).map { it.id }

    private fun outing(id: String, daysAgo: Long, restaurant: String = "resto-$id") = PastOuting(id, restaurant, today - daysAgo)

    @Test
    fun `asks the next day, and the day after at the latest`() {
        assertEquals(listOf("b", "c"), ask(outing("a", 0), outing("b", 1), outing("c", 2), outing("d", 3), outing("e", -1)))
    }

    @Test
    fun `a visit already written, that day or since, is not asked for`() {
        assertEquals(emptyList(), ask(outing("a", 1, "lu"), visits = mapOf("lu" to today - 1)))
        assertEquals(emptyList(), ask(outing("a", 2, "lu"), visits = mapOf("lu" to today)))
        assertEquals(listOf("a"), ask(outing("a", 1, "lu"), visits = mapOf("lu" to today - 2)))
    }

    @Test
    fun `each outing is asked once, again if it was moved, and two at the same place count as one`() {
        assertEquals(emptyList(), ask(outing("a", 1), asked = mapOf("a" to today - 1)))
        assertEquals(listOf("a"), ask(outing("a", 1), asked = mapOf("a" to today - 5)))
        assertEquals(listOf("a"), ask(outing("a", 1, "lu"), outing("b", 1, "lu")))
    }
}
