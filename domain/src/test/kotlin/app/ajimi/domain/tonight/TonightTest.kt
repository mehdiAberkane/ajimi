package app.ajimi.domain.tonight

import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.geo.PlacePosition
import app.ajimi.domain.hours.Closure
import app.ajimi.domain.visit.Criterion
import java.time.LocalDate
import java.time.LocalDateTime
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
    fun `only what is close enough for tonight`() {
        val lyon = LatLng(45.76, 4.84)
        fun at(id: String, latitude: Double, longitude: Double, approximate: Boolean = false) =
            lu.copy(id = id, position = PlacePosition(LatLng(latitude, longitude), approximate))
        val near = at("croix-rousse", 45.774, 4.83)
        val vienne = at("vienne", 45.525, 4.874, approximate = true)
        val newYork = at("new-york", 40.71, -74.0)
        val lost = lu.copy(id = "sans-position")
        val all = listOf(near, vienne, newYork, lost)

        val reach = Tonight.reach(all, lyon, Tonight.DEFAULT_RADIUS_KM)
        assertEquals(listOf("croix-rousse", "vienne"), reach.near.map { it.id })
        assertEquals(1 to 1, reach.farther to reach.withoutPosition)
        assertEquals(1.7, reach.near.first().distanceKm!!, 0.1)
        assertEquals(listOf("croix-rousse"), Tonight.reach(all, lyon, 5).near.map { it.id })

        val everywhere = Tonight.reach(all, lyon, null)
        assertEquals(all.map { it.id }, everywhere.near.map { it.id })
        assertEquals(0 to 0, everywhere.farther to everywhere.withoutPosition)
        assertEquals(TonightReach(all), Tonight.reach(all, null, 40), "sans position du téléphone, rien n'est écarté")
    }

    @Test
    fun `a wanted criterion must be known and good`() {
        val calm = lu.copy(criteria = mapOf(Criterion.CALM to 7.0, Criterion.FOOD to 9.0))
        val loud = bo.copy(criteria = mapOf(Criterion.CALM to 6.9, Criterion.FOOD to 8.0))
        val all = listOf(calm, loud, ki)
        fun ids(vararg wanted: Criterion) = Tonight.filter(all, TonightFilter(criteria = wanted.toSet())).map { it.id }
        assertEquals(listOf("lu", "bo", "ki"), ids())
        assertEquals(listOf("lu"), ids(Criterion.CALM))
        assertEquals(listOf("lu", "bo"), ids(Criterion.FOOD))
        assertEquals(listOf("lu"), ids(Criterion.FOOD, Criterion.CALM))
        assertEquals(emptyList(), ids(Criterion.SERVICE))
    }

    @Test
    fun `a closed place is never proposed`() {
        val closed = lu.copy(available = false)
        assertEquals(listOf("ki"), Tonight.filter(listOf(closed, ki), TonightFilter()).map { it.id })
        assertEquals(emptyList(), Tonight.filter(listOf(closed), TonightFilter(status = Status.SAFE_BET)))
    }

    /** AJI-97 */
    @Test
    fun `a place on holiday is not proposed until it opens again`() {
        val closure = Closure(LocalDate.of(2027, 8, 1), LocalDate.of(2027, 8, 15))
        val away = lu.copy(closures = listOf(closure))
        fun ids(month: Int, day: Int, hour: Int) =
            Tonight.filter(listOf(away, ki), TonightFilter(), LocalDateTime.of(2027, month, day, hour, 0)).map { it.id }
        assertEquals(listOf("lu", "ki"), ids(7, 31, 20))
        assertEquals(listOf("lu", "ki"), ids(8, 1, 1), "encore la soirée du 31")
        assertEquals(listOf("ki"), ids(8, 1, 12))
        assertEquals(listOf("ki"), ids(8, 15, 20))
        assertEquals(listOf("lu", "ki"), ids(8, 16, 12))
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

    @Test
    fun `open now keeps open places and those with unknown hours`() {
        val monday1pm = java.time.LocalDateTime.of(2026, 12, 7, 13, 0)
        val lunch = app.ajimi.domain.hours.OpeningHours.parse("Mo-Fr 12:00-14:00")
        val dinner = app.ajimi.domain.hours.OpeningHours.parse("Mo-Fr 19:00-22:00")
        val all = listOf(
            Candidate("1", "Midi", "", "", null, 0, null, hours = lunch),
            Candidate("2", "Soir", "", "", null, 0, null, hours = dinner),
            Candidate("3", "Inconnu", "", "", null, 0, null),
        )
        val open = Tonight.filter(all, TonightFilter(openNow = true), monday1pm).map { it.id }
        kotlin.test.assertEquals(listOf("1", "3"), open)
        kotlin.test.assertEquals(3, Tonight.filter(all, TonightFilter(), monday1pm).size)
    }
}
