package app.ajimi.domain.visit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CriterionTest {

    @Test
    fun `targets are part of the journal format and never change`() {
        assertEquals(
            listOf("visit-food", "visit-service", "visit-mood", "visit-calm", "visit-value"),
            Criterion.entries.map { it.target },
        )
        assertEquals(Criterion.CALM, Criterion.of("visit-calm"))
        assertNull(Criterion.of("visit"))
        assertNull(Criterion.of("visit-parking"))
    }

    @Test
    fun `averages keep the display order and skip what is not rated`() {
        val averages = Criterion.averages(
            listOf(Criterion.CALM to 9, Criterion.FOOD to 6, Criterion.CALM to 6, Criterion.VALUE to 0),
        )
        assertEquals(listOf(Criterion.FOOD to 6.0, Criterion.CALM to 7.5), averages.toList())
    }
}
