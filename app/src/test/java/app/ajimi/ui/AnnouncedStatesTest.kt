package app.ajimi.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import app.ajimi.data.local.OutingEntity
import app.ajimi.data.local.OutingRow
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.domain.restaurant.FilterValue
import app.ajimi.ui.cuisine.CuisineDialog
import app.ajimi.ui.outing.CalendarState
import app.ajimi.ui.outing.DayCell
import app.ajimi.ui.restaurant.FieldFilter
import app.ajimi.ui.restaurant.RestaurantRow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** Ce que TalkBack annonce : coché, choisi, et pas « euro euro » (AJI-134). */
@RunWith(RobolectricTestRunner::class)
class AnnouncedStatesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a restaurant being selected is announced as a checkbox, with its price in words`() {
        fun summary(name: String) =
            RestaurantSummary(RestaurantEntity(id = name, name = name, cuisine = "Thaï", priceLevel = 2, createdAt = 0), 0, null, null)
        compose.setContent {
            Column {
                RestaurantRow(summary("Chez Lu"), false, Modifier, selected = true)
                RestaurantRow(summary("Takara"), false, Modifier, selected = false)
                RestaurantRow(summary("Le Bouchon"), false, Modifier, selected = null)
            }
        }
        compose.onNode(
            isToggleable() and androidx.compose.ui.test.hasAnyDescendant(hasText("Chez Lu")),
            useUnmergedTree = true,
        ).assertIsOn()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        compose.onNode(
            isToggleable() and androidx.compose.ui.test.hasAnyDescendant(hasText("Takara")),
            useUnmergedTree = true,
        ).assertIsOff()
        compose.onNode(isToggleable() and androidx.compose.ui.test.hasAnyDescendant(hasText("Le Bouchon")), useUnmergedTree = true)
            .assertDoesNotExist()
        assert(
            compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Thaï, prix 2 sur 4"), true).fetchSemanticsNodes().size == 3,
        )
    }

    @Test
    fun `the values of a filter say whether they are checked`() {
        val values = listOf(FilterValue("1", "1", 3), FilterValue("3", "3", 5))
        compose.setContent { FieldFilter(FilterField.PRICE, values, setOf("3"), { _, _ -> }, {}) }
        compose.onNodeWithContentDescription("prix 3 sur 4").performClick()
        compose.onNodeWithContentDescription("prix 3 sur 4 (5)").assertIsOn()
        compose.onNodeWithContentDescription("prix 1 sur 4 (3)").assertIsOff()
    }

    @Test
    fun `the chosen cuisine is announced as such`() {
        compose.setContent { CuisineDialog("Thaï", listOf(Cuisine("Ramen", 0), Cuisine("Thaï", 0)), {}, {}) }
        compose.onNodeWithText("Thaï").assertIsSelected()
        compose.onNodeWithText("Ramen").assertIsNotSelected()
    }

    @Test
    fun `a day of the calendar gives its date, its outings, and whether it is chosen`() {
        val today = LocalDate.of(2026, 12, 28)
        val outing = OutingRow(OutingEntity(id = "o", dateEpochDay = today.toEpochDay(), createdAt = 0), null)
        val state = CalendarState(YearMonth.from(today), today, today, emptyList(), mapOf(today.toEpochDay() to listOf(outing)), false)
        compose.setContent {
            Column {
                Box(Modifier.size(52.dp)) { DayCell(today, state, Locale.FRANCE) {} }
                Box(Modifier.size(52.dp)) { DayCell(today.plusDays(1), state, Locale.FRANCE) {} }
            }
        }
        compose.onNodeWithContentDescription(
            "lundi 28 décembre, Aujourd'hui, 1 sortie prévue",
        ).assertIsSelected().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("mardi 29 décembre").assertIsNotSelected()
    }
}
