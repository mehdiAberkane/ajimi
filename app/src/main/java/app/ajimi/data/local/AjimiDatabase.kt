package app.ajimi.data.local

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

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
        PhotoUploadEntity::class,
        OutingEntity::class,
    ],
    version = 6,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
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

    companion object {
        const val NAME = "ajimi.db"
    }
}
