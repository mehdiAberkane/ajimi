package app.ajimi.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Synchro en arrière-plan : au lancement, au retour au premier plan, puis toutes les 30 minutes. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun syncRunner(): SyncRunner
    }

    override suspend fun doWork(): Result {
        val runner = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).syncRunner()
        runner.run()
        // Pas de dossier ou dossier inaccessible : réessayer ne servirait à rien avant une action de l'utilisateur.
        return Result.success()
    }

    companion object {
        private const val NOW = "sync-now"
        private const val PERIODIC = "sync-periodic"
        private const val AFTER_EDIT = "sync-after-edit"

        /** Délai qui regroupe une rafale de modifications (une fiche, puis sa note…) en une seule synchro. */
        private const val AFTER_EDIT_DELAY_SECONDS = 15L

        fun requestSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                AFTER_EDIT,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(AFTER_EDIT_DELAY_SECONDS, TimeUnit.SECONDS).build(),
            )
        }

        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            work.enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SyncWorker>().build())
            work.enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES).build(),
            )
        }
    }
}
