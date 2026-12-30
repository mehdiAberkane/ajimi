package app.ajimi.domain.photo

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class MemoriesTest {
    private fun memory(id: String, visit: String, resto: String, day: String?) =
        Memory(id, "sha-$id", visit, resto, "Chez $resto", day?.let { LocalDate.parse(it).toEpochDay() } ?: 0)

    private val old = memory("a", "v1", "Zoé", "2025-12-30")
    private val recent = memory("b", "v2", "Éric", "2026-01-02")
    private val sameVisit = memory("c", "v2", "Éric", "2026-01-02")
    private val undated = memory("d", "v3", "Zoé", null)
    private val front = memory("e", "", "Éric", "2026-01-20")
    private val all = listOf(old, undated, recent, sameVisit, front)

    private fun shape(groups: List<MemoryGroup>) = groups.map { (it.month ?: it.name) to it.photos.map(Memory::id) }

    @Test
    fun `by month, the latest first and the undated last`() {
        assertEquals(
            listOf(YearMonth.of(2026, 1) to listOf("e", "b", "c"), YearMonth.of(2025, 12) to listOf("a"), null to listOf("d")),
            shape(Memories.group(all, MemoryOrder.MONTH)),
        )
    }

    @Test
    fun `by restaurant, in alphabetical order`() {
        assertEquals(
            listOf("Chez Éric" to listOf("e", "b", "c"), "Chez Zoé" to listOf("a", "d")),
            shape(Memories.group(all, MemoryOrder.RESTAURANT)),
        )
    }

    @Test
    fun `by list, a photo shows in each list of its restaurant, then those in no list`() {
        val lists = mapOf("Zoé" to listOf("1" to "Tokyo", "2" to "Anniversaires"))
        assertEquals(
            listOf("Anniversaires" to listOf("a", "d"), "Tokyo" to listOf("a", "d"), null to listOf("e", "b", "c")),
            shape(Memories.group(all, MemoryOrder.LIST, lists)),
        )
    }

    @Test
    fun `one swipes between the photos of the same visit, or of the same card`() {
        assertEquals(listOf(recent, sameVisit), Memories.together(all, sameVisit))
        assertEquals(listOf(front), Memories.together(all, front))
    }

    /** AJI-175 */
    @Test
    fun `a visit with only its year comes after the months of that year`() {
        val yearOnly = memory("f", "v4", "Zoé", null).copy(year = 2026)
        val groups = Memories.group(all + yearOnly, MemoryOrder.MONTH)
        assertEquals(listOf("2026-01", "2026", "2025-12", ""), groups.map { it.key })
        assertEquals(2026 to listOf("f"), groups[1].year to groups[1].photos.map { it.id })
        assertEquals(listOf("f", "a", "d"), Memories.group(all + yearOnly, MemoryOrder.RESTAURANT).last().photos.map { it.id })
    }
}
