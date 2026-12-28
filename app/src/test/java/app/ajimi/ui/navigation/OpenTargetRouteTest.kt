package app.ajimi.ui.navigation

import app.ajimi.data.OpenTarget
import app.ajimi.data.local.OutingEntity
import app.ajimi.data.local.OutingRow
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenTargetRouteTest {
    private val atPaul = OutingRow(OutingEntity("o1", restaurantId = "paul"), restaurantName = "Chez Paul")
    private val noPlace = OutingRow(OutingEntity("o1", title = "Anniversaire"), restaurantName = null)
    private val placeDeleted = OutingRow(OutingEntity("o1", restaurantId = "paul"), restaurantName = null)
    private val deleted = OutingRow(OutingEntity("o1", restaurantId = "paul", deletedAt = 1), restaurantName = "Chez Paul")

    @Test
    fun `a reminder opens the restaurant, or the outing when there is none`() {
        val reminder = OpenTarget.OutingPlace("o1")
        assertEquals(RestaurantRoute("paul"), openRoute(reminder, atPaul))
        assertEquals(OutingEditRoute(id = "o1"), openRoute(reminder, noPlace))
        assertEquals(OutingEditRoute(id = "o1"), openRoute(reminder, placeDeleted))
    }

    @Test
    fun `the outing itself can be asked for`() {
        assertEquals(OutingEditRoute(id = "o1"), openRoute(OpenTarget.Outing("o1"), atPaul))
    }

    @Test
    fun `after an outing, its visit is ready to write, on its day`() {
        val followUp = OpenTarget.OutingVisit("o1")
        val past = atPaul.copy(outing = atPaul.outing.copy(dateEpochDay = 20_000))
        assertEquals(VisitEditRoute("paul", dateEpochDay = 20_000), openRoute(followUp, past))
        assertEquals(RestaurantRoute("paul"), openRoute(followUp, past, visited = true))
        assertEquals(OutingEditRoute(id = "o1"), openRoute(followUp, placeDeleted))
    }

    @Test
    fun `an outing deleted since leads to the calendar, not to an empty form`() {
        listOf(OpenTarget.Outing("o1"), OpenTarget.OutingPlace("o1"), OpenTarget.OutingVisit("o1")).forEach { target ->
            assertEquals(CalendarRoute, openRoute(target, deleted))
            assertEquals(CalendarRoute, openRoute(target, null))
        }
    }

    @Test
    fun `the widget and the other notifications name their screen`() {
        assertEquals(TonightRoute, openRoute(OpenTarget.Tonight, null))
        assertEquals(CalendarRoute, openRoute(OpenTarget.Calendar, null))
        assertEquals(AchievementsRoute, openRoute(OpenTarget.Achievements, null))
        assertEquals(RestaurantRoute("paul"), openRoute(OpenTarget.Restaurant("paul"), null))
    }

    @Test
    fun `the shortcuts of the icon name their screen`() {
        assertEquals(VisitPlaceRoute, openRoute(OpenTarget.NewVisit, null))
        assertEquals(NearbyRoute, openRoute(OpenTarget.Nearby, null))
        assertEquals(RestaurantEditRoute(), openRoute(OpenTarget.AddRestaurant, null))
    }
}
