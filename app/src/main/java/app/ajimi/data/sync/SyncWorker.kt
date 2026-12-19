package app.ajimi.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/**
 * Synchro en arrière-plan : au lancement, au retour au premier plan, après une modification, et toutes les deux heures
 * pour recevoir ce que les autres membres ont fait (AJI-49). Toujours avec du réseau ; la synchro périodique attend en
 * plus que la batterie ne soit pas faible.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun syncRunner(): SyncRunner
    }

    override suspend fun doWork(): Result {
        val runner = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).syncRunner()
        runner.run()
        return if (shouldRetry(runner.status.value, runAttemptCount)) Result.retry() else Result.success()
    }

    companion object {
        private const val NOW = "sync-now"
        private const val PERIODIC = "sync-periodic"
        private const val AFTER_EDIT = "sync-after-edit"

        /** Délai qui regroupe une rafale de modifications (une fiche, puis sa note…) en une seule synchro. */
        private const val AFTER_EDIT_DELAY_SECONDS = 15L

        /** La synchro part déjà à l'ouverture et après chaque modification : le rythme de fond peut rester lent. */
        internal const val PERIOD_HOURS = 2L

        /** Nouveaux essais après une coupure : 30 s, 1 min, 2 min, 4 min, 8 min, puis on attend la prochaine occasion. */
        internal const val MAX_ATTEMPTS = 5
        private const val BACKOFF_SECONDS = 30L

        /**
         * Seule une coupure de réseau vaut un nouvel essai. Un dossier inaccessible, un téléphone retiré du carnet ou un
         * quota atteint attendent une action de l'utilisateur ou le lendemain : réessayer ne servirait à rien.
         */
        internal fun shouldRetry(status: SyncStatus, attempt: Int): Boolean =
            status is SyncStatus.Failed && status.reason == SyncFailure.NETWORK && attempt < MAX_ATTEMPTS

        /** Firebase ne marche pas sans réseau ; un dossier partagé non plus ne part chez les autres qu'avec lui. */
        private fun network() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)

        internal val periodicConstraints: Constraints = network().setRequiresBatteryNotLow(true).build()
        private val immediateConstraints: Constraints = network().build()

        private fun <B : WorkRequest.Builder<B, *>> B.retrying(): B =
            setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)

        fun requestSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                AFTER_EDIT,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setInitialDelay(AFTER_EDIT_DELAY_SECONDS, TimeUnit.SECONDS)
                    .setConstraints(immediateConstraints)
                    .retrying()
                    .build(),
            )
        }

        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            work.enqueueUniqueWork(
                NOW,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(immediateConstraints).retrying().build(),
            )
            // UPDATE et non KEEP : les téléphones déjà réglés sur 30 minutes sans contrainte prennent le nouveau rythme.
            work.enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<SyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                    .setConstraints(periodicConstraints)
                    .retrying()
                    .build(),
            )
        }
    }
}
