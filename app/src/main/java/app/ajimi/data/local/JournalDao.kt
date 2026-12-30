package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import app.ajimi.domain.journal.DeferredSize

@Dao
interface JournalDao {
    @Query("SELECT EXISTS(SELECT 1 FROM journal WHERE id = :id)")
    suspend fun exists(id: String): Boolean

    @Query("SELECT * FROM journal WHERE id = :id")
    suspend fun entry(id: String): JournalEntryEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM journal)")
    suspend fun any(): Boolean

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: JournalEntryEntity)

    @Query("SELECT * FROM journal WHERE pushed = 0 ORDER BY hlc LIMIT :limit")
    suspend fun pending(limit: Int): List<JournalEntryEntity>

    @Query("SELECT * FROM journal WHERE pushed = 0 AND authorId = :author ORDER BY hlc LIMIT :limit")
    suspend fun pendingOf(author: String, limit: Int): List<JournalEntryEntity>

    /** Tout est à renvoyer : on change de transport. */
    @Query("UPDATE journal SET pushed = 0")
    suspend fun markAllPending()

    /**
     * Le repère de ce que le transport actuel a déjà reçu (AJI-93) : toutes les entrées jusqu'à ce rang d'insertion
     * sont envoyées. Les entrées ne sont jamais réinsérées : le rang (rowid) suit l'ordre d'arrivée.
     * [author] : le transport ne reçoit de ce téléphone que les entrées de ce membre (Firebase) ; les autres ne comptent pas.
     */
    @Query(
        """
        SELECT COALESCE(
            (SELECT MIN(rowid) - 1 FROM journal WHERE pushed = 0 AND (:author IS NULL OR authorId = :author)),
            (SELECT COALESCE(MAX(rowid), 0) FROM journal)
        )
        """,
    )
    suspend fun pushedMark(author: String?): Long

    /** Au retour vers un transport : il a déjà ce qui précède [mark], le reste est à lui envoyer. */
    @Query("UPDATE journal SET pushed = CASE WHEN rowid <= :mark THEN 1 ELSE 0 END")
    suspend fun markPendingAfter(mark: Long)

    @Query("UPDATE journal SET pushed = 1 WHERE id IN (:ids)")
    suspend fun markPushed(ids: List<String>)

    /**
     * Les entrées qui comptent encore (AJI-110) : celles qui donnent sa valeur actuelle à au moins un champ, celles
     * d'une entité sans aucun champ, celles pas encore appliquées ou pas encore envoyées. Les rejouer seules redonne le
     * même carnet : chaque champ garde la valeur de l'entrée la plus récente, et celle-là est gardée.
     */
    @Query(
        """
        SELECT * FROM journal j WHERE j.applied = 0 OR j.pushed = 0
            OR EXISTS (SELECT 1 FROM field_clock c WHERE c.entityType = j.entityType AND c.entityId = j.entityId AND c.hlc = j.hlc)
            OR NOT EXISTS (SELECT 1 FROM field_clock c WHERE c.entityType = j.entityType AND c.entityId = j.entityId)
        ORDER BY j.hlc
        """,
    )
    suspend fun stillCounting(): List<JournalEntryEntity>

    /**
     * Oublie les entrées qui ne comptent plus ([stillCounting]) : remplacées, appliquées et envoyées. La dernière
     * insérée reste toujours : le rang d'insertion ne doit jamais reculer ([pushedMark]). @return combien.
     */
    @Query(
        """
        DELETE FROM journal WHERE applied = 1 AND pushed = 1
            AND rowid < (SELECT MAX(rowid) FROM journal)
            AND NOT EXISTS (SELECT 1 FROM field_clock c WHERE c.entityType = journal.entityType AND c.entityId = journal.entityId AND c.hlc = journal.hlc)
            AND EXISTS (SELECT 1 FROM field_clock c WHERE c.entityType = journal.entityType AND c.entityId = journal.entityId)
        """,
    )
    suspend fun forgetReplaced(): Int

    /** Les entrées gardées pour plus tard, datées après [after] et jusqu'à [until]. */
    @Query("SELECT id FROM journal WHERE applied = 0 AND hlc > :after AND hlc <= :until ORDER BY hlc")
    suspend fun deferred(after: String = "", until: String = "~"): List<String>

    @Query("SELECT * FROM journal WHERE id IN (:ids) ORDER BY hlc")
    suspend fun entries(ids: List<String>): List<JournalEntryEntity>

    @Query("SELECT * FROM journal WHERE hlc = :hlc AND entityType = :type AND entityId = :id")
    suspend fun entriesAt(type: String, id: String, hlc: String): List<JournalEntryEntity>

    @Query("SELECT COUNT(*) AS count, COALESCE(SUM(LENGTH(fields)), 0) AS chars FROM journal WHERE applied = 0 AND authorId = :authorId")
    suspend fun deferredBy(authorId: String): DeferredSize

    @Query("UPDATE journal SET applied = 1 WHERE id = :id")
    suspend fun markApplied(id: String)

    /** La dernière heure du journal, jusqu'à [ceiling] : pas celles d'une date fausse, loin dans le futur (AJI-111). */
    @Query("SELECT MAX(hlc) FROM journal WHERE hlc <= :ceiling")
    suspend fun maxHlc(ceiling: String): String?

    @Query("SELECT field, hlc FROM field_clock WHERE entityType = :type AND entityId = :id")
    suspend fun clocks(type: String, id: String): List<FieldClockRow>

    @Upsert
    suspend fun upsertClocks(clocks: List<FieldClockEntity>)
}

data class FieldClockRow(val field: String, val hlc: String)

@Dao
interface MemberDao {
    @Query("SELECT * FROM member WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    fun observeActive(): kotlinx.coroutines.flow.Flow<List<MemberEntity>>
}

/** Lecture et écriture brutes des entités, utilisées seulement par le journal. */
@Dao
interface EntityDao {
    @Query("SELECT * FROM member WHERE id = :id")
    suspend fun member(id: String): MemberEntity?

    @Upsert suspend fun upsert(entity: MemberEntity)

    @Query("SELECT * FROM restaurant WHERE id = :id")
    suspend fun restaurant(id: String): RestaurantEntity?

    @Upsert suspend fun upsert(entity: RestaurantEntity)

    @Query("SELECT * FROM visit WHERE id = :id")
    suspend fun visit(id: String): VisitEntity?

    @Upsert suspend fun upsert(entity: VisitEntity)

    @Query("SELECT * FROM dish WHERE id = :id")
    suspend fun dish(id: String): DishEntity?

    @Upsert suspend fun upsert(entity: DishEntity)

    @Query("SELECT * FROM rating WHERE id = :id")
    suspend fun rating(id: String): RatingEntity?

    @Upsert suspend fun upsert(entity: RatingEntity)

    @Query("SELECT * FROM person WHERE id = :id")
    suspend fun person(id: String): PersonEntity?

    @Upsert suspend fun upsert(entity: PersonEntity)

    @Query("SELECT * FROM visit_person WHERE id = :id")
    suspend fun visitPerson(id: String): VisitPersonEntity?

    @Upsert suspend fun upsert(entity: VisitPersonEntity)

    @Query("SELECT * FROM photo WHERE id = :id")
    suspend fun photo(id: String): PhotoEntity?

    @Upsert suspend fun upsert(entity: PhotoEntity)

    @Query("SELECT * FROM outing WHERE id = :id")
    suspend fun outing(id: String): OutingEntity?

    @Upsert suspend fun upsert(entity: OutingEntity)

    @Query("SELECT * FROM cuisine WHERE id = :id")
    suspend fun cuisine(id: String): CuisineEntity?

    @Upsert suspend fun upsert(entity: CuisineEntity)

    @Query("SELECT * FROM theme_list WHERE id = :id")
    suspend fun themeList(id: String): ThemeListEntity?

    @Upsert suspend fun upsert(entity: ThemeListEntity)

    @Query("SELECT * FROM theme_list_item WHERE id = :id")
    suspend fun themeListItem(id: String): ThemeListItemEntity?

    @Upsert suspend fun upsert(entity: ThemeListItemEntity)

    @Query("SELECT * FROM tonight_vote WHERE id = :id")
    suspend fun tonightVote(id: String): TonightVoteEntity?

    @Upsert suspend fun upsert(entity: TonightVoteEntity)

    @Query("SELECT * FROM dish_wish WHERE id = :id")
    suspend fun dishWish(id: String): DishWishEntity?

    @Upsert suspend fun upsert(entity: DishWishEntity)

    @Query("SELECT * FROM restaurant_verdict WHERE id = :id")
    suspend fun restaurantVerdict(id: String): RestaurantVerdictEntity?

    @Upsert suspend fun upsert(entity: RestaurantVerdictEntity)

    @Query("SELECT * FROM visit_opinion WHERE id = :id")
    suspend fun visitOpinion(id: String): VisitOpinionEntity?

    @Upsert suspend fun upsert(entity: VisitOpinionEntity)

    @Query("SELECT * FROM notebook_settings WHERE id = :id")
    suspend fun notebookSettings(id: String): NotebookSettingsEntity?

    @Upsert suspend fun upsert(entity: NotebookSettingsEntity)
}
