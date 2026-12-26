package app.ajimi.domain.notify

import app.ajimi.domain.visit.VisitDate
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LongTimeNoSeeTest {
    private val today = LocalDate.of(2026, 12, 9)
    private fun r(id: String, average: Double?, last: LocalDate?) = VisitedRestaurant(id, "Resto $id", average, last?.toEpochDay())

    @Test
    fun `picks the best loved restaurant not seen for three months`() {
        val restaurants = listOf(
            r("recent", 9.5, today.minusMonths(2)),
            r("meh", 7.5, today.minusMonths(8)),
            r("good", 8.5, today.minusMonths(5)),
            r("best", 9.0, today.minusMonths(3)),
            r("never", null, null),
            r("unvisited", 9.0, null),
        )
        assertEquals(LongTimeReminder("best", "Resto best", 9.0, 3), LongTimeNoSee.pick(restaurants, today))
    }

    @Test
    fun `an unknown visit day is not 1970`() {
        val undated = VisitedRestaurant("a", "Resto a", 9.5, VisitDate.UNKNOWN)
        assertNull(LongTimeNoSee.pick(listOf(undated), today))
        assertEquals("b", LongTimeNoSee.pick(listOf(undated, r("b", 8.0, today.minusMonths(4))), today)?.id)
    }

    @Test
    fun `ties go to the one not seen for the longest`() {
        val restaurants = listOf(r("a", 9.0, today.minusMonths(4)), r("b", 9.0, today.minusMonths(14)))
        assertEquals(14, LongTimeNoSee.pick(restaurants, today)?.months)
        assertEquals("b", LongTimeNoSee.pick(restaurants, today)?.id)
    }

    @Test
    fun `stays quiet`() {
        val restaurants = listOf(r("a", 9.0, today.minusMonths(4)), r("b", 8.0, today.minusMonths(6)))
        val day = today.toEpochDay()
        // Une sortie est déjà prévue chez a.
        assertEquals("b", LongTimeNoSee.pick(restaurants, today, planned = setOf("a"))?.id)
        // Un rappel il y a 3 jours : rien cette semaine.
        assertNull(LongTimeNoSee.pick(restaurants, today, lastReminderDay = day - 3))
        assertEquals("a", LongTimeNoSee.pick(restaurants, today, lastReminderDay = day - 7)?.id)
        // a a fermé : on ne propose pas d'y retourner.
        assertEquals("b", LongTimeNoSee.pick(restaurants.map { it.copy(available = it.id != "a") }, today)?.id)
        // a rappelé il y a un mois : pas encore ; il y a 3 mois : de nouveau.
        assertEquals("b", LongTimeNoSee.pick(restaurants, today, remindedOn = mapOf("a" to day - 30))?.id)
        assertEquals("a", LongTimeNoSee.pick(restaurants, today, remindedOn = mapOf("a" to day - 90))?.id)
        assertNull(LongTimeNoSee.pick(restaurants, today, remindedOn = mapOf("a" to day - 30, "b" to day - 30)))
    }
}
