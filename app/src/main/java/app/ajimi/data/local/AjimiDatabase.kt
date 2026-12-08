package app.ajimi.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Base locale : la source de vérité de l'app. La synchro ne fait que transporter le journal des changements.
 *
 * Toute évolution du schéma passe par une migration testée (schémas exportés dans app/schemas),
 * jamais par une destruction de la base.
 */
@Database(
    entities = [AppMetaEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AjimiDatabase : RoomDatabase() {
    abstract fun appMetaDao(): AppMetaDao

    companion object {
        const val NAME = "ajimi.db"
    }
}
