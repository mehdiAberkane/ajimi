package app.ajimi.domain.tonight

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TonightTest {

    private val lu = Candidate("lu", "Chez Lu", "Oberkampf", "Thaï", 2, visitCount = 3, average = 8.5, personIds = setOf("julie"))
    private val ki = Candidate("ki", "Kintaro", "Opéra", "Japonais", 1, visitCount = 0, average = null)
    private val bo = Candidate("bo", "Bofinger", "Bastille", "Brasserie", 4, visitCount = 1, average = 6.0)
    private val za = Candidate("za", "Zazie", "oberkampf", "", null, visitCount = 0, average = null)
    private val all = listOf(lu, ki, bo, za)

    private fun ids(f: TonightFilter) = Tonight.filter(all, f).map { it.id }

    @Test
    fun `filters combine`() {
        assertEquals(listOf("lu", "za"), ids(TonightFilter(districts = setOf("Oberkampf"))))
        assertEquals(listOf("ki"), ids(TonightFilter(cuisines = setOf("japonais"))))
        assertEquals(listOf("lu", "ki", "za"), ids(TonightFilter(maxPrice = 2)))
        assertEquals(listOf("ki", "za"), ids(TonightFilter(status = Status.TO_TRY)))
        assertEquals(listOf("lu"), ids(TonightFilter(status = Status.SAFE_BET)))
        assertEquals(listOf("lu"), ids(TonightFilter(withPerson = "julie")))
        assertEquals(listOf("za"), ids(TonightFilter(districts = setOf("Oberkampf"), status = Status.TO_TRY)))
    }

    @Test
    fun `choices have no duplicates`() {
        assertEquals(listOf("Bastille", "Oberkampf", "Opéra"), Tonight.choices(all.map { it.district }))
        assertEquals(listOf("Brasserie", "Japonais", "Thaï"), Tonight.choices(all.map { it.cuisine }))
    }

    @Test
    fun `a random pick avoids the previous one when it can`() {
        repeat(20) { seed -> assertEquals("ki", Tonight.pick(listOf(lu, ki), previous = "lu", random = Random(seed))?.id) }
        assertEquals("lu", Tonight.pick(listOf(lu), previous = "lu")?.id)
        assertNull(Tonight.pick(emptyList()))
    }
}
