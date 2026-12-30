package app.ajimi.data.local

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteTable
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec

/**
 * Base locale : la source de vérité de l'app. La synchro ne fait que transporter le journal des changements.
 *
 * Toute évolution du schéma passe par une migration testée (schémas exportés dans app/schemas),
 * jamais par une destruction de la base.
 */
@Database(
    entities = [
        AppMetaEntity::class,
        MemberEntity::class,
        RestaurantEntity::class,
        VisitEntity::class,
        DishEntity::class,
        RatingEntity::class,
        PersonEntity::class,
        VisitPersonEntity::class,
        PhotoEntity::class,
        FieldClockEntity::class,
        JournalEntryEntity::class,
        PhotoWaitingEntity::class,
        OutingEntity::class,
        ThemeListEntity::class,
        ThemeListItemEntity::class,
        TonightVoteEntity::class,
        DishWishEntity::class,
        RestaurantVerdictEntity::class,
        CuisineEntity::class,
        VisitOpinionEntity::class,
        NotebookSettingsEntity::class,
    ],
    version = 23,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7, spec = AjimiDatabase.DropPhotoUpload::class),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11),
        AutoMigration(from = 11, to = 12),
        AutoMigration(from = 12, to = 13),
        AutoMigration(from = 13, to = 14),
        AutoMigration(from = 14, to = 15),
        AutoMigration(from = 15, to = 16),
        AutoMigration(from = 16, to = 17),
        AutoMigration(from = 17, to = 18),
        AutoMigration(from = 18, to = 19),
        AutoMigration(from = 19, to = 20),
        AutoMigration(from = 20, to = 21),
        AutoMigration(from = 21, to = 22),
        AutoMigration(from = 22, to = 23),
    ],
)
@TypeConverters(Converters::class)
abstract class AjimiDatabase : RoomDatabase() {
    abstract fun appMetaDao(): AppMetaDao
    abstract fun journalDao(): JournalDao
    abstract fun entityDao(): EntityDao
    abstract fun memberDao(): MemberDao
    abstract fun restaurantDao(): RestaurantDao
    abstract fun visitDao(): VisitDao
    abstract fun personDao(): PersonDao
    abstract fun dishDao(): DishDao
    abstract fun photoDao(): PhotoDao
    abstract fun backupDao(): BackupDao
    abstract fun outingDao(): OutingDao
    abstract fun achievementDao(): AchievementDao
    abstract fun cuisineDao(): CuisineDao
    abstract fun themeListDao(): ThemeListDao
    abstract fun tonightVoteDao(): TonightVoteDao
    abstract fun dishWishDao(): DishWishDao
    abstract fun duplicateDao(): DuplicateDao
    abstract fun budgetDao(): BudgetDao
    abstract fun trashDao(): TrashDao

    /** La liste des photos envoyées : la synchro regarde maintenant ce que le dossier contient vraiment (AJI-45). */
    @DeleteTable(tableName = "photo_upload")
    class DropPhotoUpload : AutoMigrationSpec

    companion object {
        const val NAME = "ajimi.db"
    }
}
