package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.BudgetDao
import app.ajimi.data.local.NotebookSettingsEntity
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.stats.MonthlyCap
import app.ajimi.ui.Today
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

/** Le plafond du mois (AJI-162), le même pour tous les membres du carnet. */
@Singleton
class BudgetRepository @Inject constructor(private val dao: BudgetDao, private val session: NotebookSession, private val today: Today) {
    /** `null` sans plafond. Suit les visites saisies, et repart de zéro au changement de mois. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<MonthlyCap?> = today.observe { YearMonth.from(it) }.flatMapLatest { month ->
        combine(
            dao.observeSettings(),
            dao.observeSpent(month.atDay(1).toEpochDay(), month.atEndOfMonth().toEpochDay()),
        ) { settings, spent -> MonthlyCap.of(month, settings?.takeIf { it.deletedAt == null }?.monthlyCapCents, spent) }
    }.distinctUntilChanged()

    /** [cents] `null` : plus de plafond. */
    suspend fun setCap(cents: Long?) {
        val before = dao.settings()
        val after = (before ?: NotebookSettingsEntity()).copy(monthlyCapCents = cents?.takeIf { it in MonthlyCap.bounds }, deletedAt = null)
        session.save(EntityType.NOTEBOOK_SETTINGS, after.id, before, after, NotebookSettingsEntity.serializer())
    }
}
