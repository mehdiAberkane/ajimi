package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.OutingDao
import app.ajimi.data.local.OutingEntity
import app.ajimi.data.local.OutingRow
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.outing.OutingFields
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OutingRepository @Inject constructor(
    private val dao: OutingDao,
    private val session: NotebookSession,
) {
    fun observeBetween(from: LocalDate, to: LocalDate): Flow<List<OutingRow>> =
        dao.observeBetween(from.toEpochDay(), to.toEpochDay())

    fun observeFrom(from: LocalDate): Flow<List<OutingRow>> = dao.observeFrom(from.toEpochDay())

    suspend fun get(id: String): OutingEntity? = dao.get(id)

    suspend fun row(id: String): OutingRow? = dao.row(id)

    /** Crée une sortie ([id] nul) ou la modifie. @return son id. */
    suspend fun save(id: String?, fields: OutingFields, now: Long = System.currentTimeMillis()): String {
        val before = id?.let { dao.get(it) }
        val base = before ?: OutingEntity(id = UuidV7.generate(now), createdAt = now)
        val after = base.copy(
            restaurantId = fields.restaurantId,
            title = fields.title,
            dateEpochDay = fields.dateEpochDay,
            minuteOfDay = fields.minuteOfDay,
            note = fields.note,
            reminderMinutes = fields.reminderMinutes,
        )
        session.save(EntityType.OUTING, after.id, before, after, OutingEntity.serializer())
        return after.id
    }

    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.OUTING, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }
}
