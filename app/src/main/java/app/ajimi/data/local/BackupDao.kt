package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query

/** Lectures en bloc pour la sauvegarde du carnet. */
@Dao
interface BackupDao {
    @Query("SELECT COUNT(*) FROM journal")
    suspend fun journalCount(): Int

    /** Le journal dans l'ordre de ses horloges, page par page après (hlc, id). */
    @Query("SELECT * FROM journal WHERE hlc > :hlc OR (hlc = :hlc AND id > :id) ORDER BY hlc, id LIMIT :limit")
    suspend fun journalAfter(hlc: String, id: String, limit: Int): List<JournalEntryEntity>

    @Query("SELECT * FROM member ORDER BY name COLLATE NOCASE")
    suspend fun members(): List<MemberEntity>

    @Query("SELECT * FROM restaurant WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    suspend fun restaurants(): List<RestaurantEntity>

    @Query("SELECT * FROM visit WHERE deletedAt IS NULL ORDER BY $VISIT_SORT_DAY, createdAt")
    suspend fun visits(): List<VisitEntity>

    @Query("SELECT * FROM person")
    suspend fun persons(): List<PersonEntity>

    @Query("SELECT * FROM dish WHERE deletedAt IS NULL ORDER BY createdAt")
    suspend fun dishes(): List<DishEntity>

    @Query("SELECT * FROM rating WHERE deletedAt IS NULL")
    suspend fun ratings(): List<RatingEntity>

    @Query("SELECT * FROM visit_opinion WHERE deletedAt IS NULL")
    suspend fun opinions(): List<VisitOpinionEntity>
}
