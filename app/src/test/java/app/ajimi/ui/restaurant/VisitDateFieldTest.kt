package app.ajimi.ui.restaurant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.ajimi.domain.visit.VisitDate
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** AJI-175 : l'app demande le jour ou l'année, elle n'en invente pas. */
@RunWith(RobolectricTestRunner::class)
class VisitDateFieldTest {
    @get:Rule
    val compose = createComposeRule()

    private var date by mutableStateOf<Pair<Long, Int?>>(VisitDate.UNKNOWN to null)

    private fun show() = compose.setContent { VisitDateField(date.first, date.second, { day, year -> date = day to year }) }

    @Test
    fun `an exact day can become a year or nothing, and come back`() {
        val day = LocalDate.of(2025, 3, 2).toEpochDay()
        date = day to null
        show()
        compose.onNodeWithText("Jour exact").assertIsSelected()
        compose.onNodeWithText("Année").performClick()
        assertEquals(day to null, date, "rien ne change avant d'avoir dit laquelle")
        val year = LocalDate.now().year - 1
        compose.onNodeWithText("$year").performClick()
        assertEquals(VisitDate.UNKNOWN to year, date)
        compose.onNodeWithText("En $year").assertExists()
        compose.onNodeWithText("Inconnue").performClick()
        assertEquals(VisitDate.UNKNOWN to null, date)
        compose.onNodeWithText("Inconnue").assertIsSelected()
        compose.onNodeWithText("Année").performClick()
        assertEquals(VisitDate.UNKNOWN to year, date, "déjà choisie ici")
        compose.onNodeWithText("Jour exact").performClick()
        assertEquals(day to null, date)
    }

    @Test
    fun `leaving the choice of a day keeps the date unknown`() {
        show()
        compose.onNodeWithText("Jour exact").performClick()
        compose.onNodeWithText("Annuler").performClick()
        assertEquals(VisitDate.UNKNOWN to null, date)
        compose.onNodeWithText("Inconnue").assertIsSelected()
    }

    @Test
    fun `no year to come is offered`() {
        show()
        compose.onNodeWithText("Année").performClick()
        compose.onNodeWithText("${LocalDate.now().year}").assertExists()
        compose.onNodeWithText("${LocalDate.now().year + 1}").assertDoesNotExist()
    }
}
