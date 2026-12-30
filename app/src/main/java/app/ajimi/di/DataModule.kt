package app.ajimi.di

import android.content.Context
import androidx.room.Room
import app.ajimi.data.RoomAppMetaRepository
import app.ajimi.data.local.AchievementDao
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.AppMetaDao
import app.ajimi.data.local.BackupDao
import app.ajimi.data.local.BudgetDao
import app.ajimi.data.local.CuisineDao
import app.ajimi.data.local.DishDao
import app.ajimi.data.local.DishWishDao
import app.ajimi.data.local.DuplicateDao
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.OutingDao
import app.ajimi.data.local.PersonDao
import app.ajimi.data.local.PhotoDao
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.local.ThemeListDao
import app.ajimi.data.local.TonightVoteDao
import app.ajimi.data.local.TrashDao
import app.ajimi.data.local.VisitDao
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.places.GooglePlaceLoader
import app.ajimi.data.places.PlacesAccess
import app.ajimi.data.sync.ConfiguredSyncTransports
import app.ajimi.data.sync.SyncTransports
import app.ajimi.data.sync.SyncTrigger
import app.ajimi.data.sync.WorkManagerSyncTrigger
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.notebook.ObserveNotebookStatus
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AjimiDatabase =
        Room.databaseBuilder(context, AjimiDatabase::class.java, AjimiDatabase.NAME).build()

    @Provides
    fun appMetaDao(db: AjimiDatabase): AppMetaDao = db.appMetaDao()

    @Provides
    fun googlePlaceLoader(access: PlacesAccess): GooglePlaceLoader = access.loader

    @Provides
    fun memberDao(db: AjimiDatabase): MemberDao = db.memberDao()

    @Provides
    fun restaurantDao(db: AjimiDatabase): RestaurantDao = db.restaurantDao()

    @Provides
    fun visitDao(db: AjimiDatabase): VisitDao = db.visitDao()

    @Provides
    fun personDao(db: AjimiDatabase): PersonDao = db.personDao()

    @Provides
    fun dishDao(db: AjimiDatabase): DishDao = db.dishDao()

    @Provides
    fun photoDao(db: AjimiDatabase): PhotoDao = db.photoDao()

    @Provides
    fun backupDao(db: AjimiDatabase): BackupDao = db.backupDao()

    @Provides
    fun outingDao(db: AjimiDatabase): OutingDao = db.outingDao()

    @Provides
    fun achievementDao(db: AjimiDatabase): AchievementDao = db.achievementDao()

    @Provides
    fun cuisineDao(db: AjimiDatabase): CuisineDao = db.cuisineDao()

    @Provides
    fun themeListDao(db: AjimiDatabase): ThemeListDao = db.themeListDao()

    @Provides
    fun budgetDao(db: AjimiDatabase): BudgetDao = db.budgetDao()

    @Provides
    fun tonightVoteDao(db: AjimiDatabase): TonightVoteDao = db.tonightVoteDao()

    @Provides
    fun dishWishDao(db: AjimiDatabase): DishWishDao = db.dishWishDao()

    @Provides
    fun duplicateDao(db: AjimiDatabase): DuplicateDao = db.duplicateDao()

    @Provides
    fun trashDao(db: AjimiDatabase): TrashDao = db.trashDao()

    @Provides
    @Singleton
    fun localPhotoFiles(@ApplicationContext context: Context): LocalPhotoFiles = LocalPhotoFiles.of(context)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun appMetaRepository(impl: RoomAppMetaRepository): AppMetaRepository

    @Binds
    abstract fun syncTransports(impl: ConfiguredSyncTransports): SyncTransports

    @Binds
    abstract fun syncTrigger(impl: WorkManagerSyncTrigger): SyncTrigger
}

/** Les cas d'usage du domaine sont du Kotlin pur : on les construit ici plutôt que de les annoter. */
@Module
@InstallIn(SingletonComponent::class)
object UseCaseModule {

    @Provides
    fun observeNotebookStatus(meta: AppMetaRepository): ObserveNotebookStatus = ObserveNotebookStatus(meta)
}
