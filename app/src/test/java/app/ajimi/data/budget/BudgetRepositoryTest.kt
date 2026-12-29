package app.ajimi.data.budget

import app.ajimi.data.BudgetRepository
import app.ajimi.data.NoTransports
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.stats.MonthlyCap
import app.ajimi.domain.visit.VisitFields
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.ui.Today
import app.ajimi.ui.stats.capText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le plafond du mois (AJI-162), de la saisie d'une visite à l'autre téléphone. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "fr")
class BudgetRepositoryTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private var now = LocalDateTime.of(2026, 12, 18, 19, 30)
    private val december = YearMonth.of(2026, 12)

    @AfterTest
    fun close() = phone.close()

    private fun budget(of: TestNotebook) = BudgetRepository(of.db.budgetDao(), of.session, Today { now })

    private fun folderOnly(folder: InMemorySyncBackend) = object : NoTransports() {
        override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
    }

    @Test
    fun `what is left follows the visits of the month, on both phones`() = runTest {
        phone.start()
        val budget = budget(phone)
        assertNull(budget.observe().first())
        budget.setCap(200_00)
        assertEquals(MonthlyCap(december, 200_00, 0), budget.observe().first())

        val lu = RestaurantRepository(phone.db.restaurantDao(), phone.session)
            .save(null, RestaurantFields("Lu", "", "", "", null, emptyList(), "", ""))
        val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
        suspend fun visit(day: LocalDate, cents: Long?) = visits.save(null, lu, VisitFields(day.toEpochDay(), cents, ""))
        visit(LocalDate.of(2026, 12, 1), 65_00)
        visit(LocalDate.of(2026, 12, 31), 50_00)
        visit(LocalDate.of(2026, 12, 12), null)
        visit(LocalDate.of(2026, 11, 30), 90_00)
        visit(LocalDate.of(2027, 1, 1), 90_00)
        assertEquals(MonthlyCap(december, 200_00, 115_00), budget.observe().first())

        val folder = InMemorySyncBackend()
        assertTrue(phone.syncRunner(folderOnly(folder)).run())
        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            assertTrue(other.syncRunner(folderOnly(folder)).run())
            assertEquals(85_00, budget(other).observe().first()?.leftCents)
            budget(other).setCap(100_00)
            assertTrue(other.syncRunner(folderOnly(folder)).run())
        }
        assertTrue(phone.syncRunner(folderOnly(folder)).run())
        assertTrue(budget.observe().first()!!.isOver)

        now = now.plusMonths(1)
        assertEquals(MonthlyCap(YearMonth.of(2027, 1), 100_00, 90_00), budget.observe().first())
        budget.setCap(null)
        assertNull(budget.observe().first())
    }

    @Test
    fun `the month reads in plain words`() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("Il reste 85 € en décembre", capText(context, MonthlyCap(december, 200_00, 115_00)))
        assertEquals("Plafond de décembre dépassé de 12,50 €", capText(context, MonthlyCap(december, 100_00, 112_50)))
        assertEquals(1f, MonthlyCap(december, 100_00, 112_50).used)
        assertNull(MonthlyCap.of(december, 0, 10), "une valeur reçue hors bornes ne compte pas")
    }
}
