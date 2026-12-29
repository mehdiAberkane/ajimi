package app.ajimi.ui.nearby

import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.restaurant.PlaceStatus
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NearbyStateTest {
    private val here = LatLng(48.8566, 2.3522)

    private fun resto(id: String, latitude: Double?, status: PlaceStatus = PlaceStatus.OPEN, url: String = "") = RestaurantSummary(
        RestaurantEntity(
            id = id,
            name = id,
            latitude = latitude,
            longitude = latitude?.let {
                here.longitude
            },
            sourceUrl = url,
            placeStatus = status.wire,
        ),
        visitCount = 0,
        averageScore = null,
        lastVisitEpochDay = null,
    )

    @Test
    fun `nothing is listed before the position is known`() {
        val state = nearbyState(listOf(resto("a", here.latitude)), here = null, Locating.IN_PROGRESS, radiusKm = 2)
        assertTrue(state.rows.isEmpty())
        assertEquals(Locating.IN_PROGRESS, state.locating)
    }

    @Test
    fun `open restaurants to try come nearest first, closed ones are left out`() {
        val state = nearbyState(
            listOf(
                resto("loin", here.latitude + 0.015),
                resto("près", here.latitude + 0.002),
                resto("fermé", here.latitude + 0.001, PlaceStatus.CLOSED),
                resto("congés", here.latitude + 0.001).let { r ->
                    r.copy(restaurant = r.restaurant.copy(closures = listOf("2027-08-01/2027-08-15")))
                },
                resto("sans", null),
            ),
            here,
            Locating.FOUND,
            radiusKm = 2,
            today = LocalDate.of(2027, 8, 15),
        )
        assertEquals(listOf("près", "loin"), state.rows.map { it.summary.restaurant.id })
        assertEquals(1, state.withoutPosition)
        assertEquals(2, state.radiusKm)
    }
}
