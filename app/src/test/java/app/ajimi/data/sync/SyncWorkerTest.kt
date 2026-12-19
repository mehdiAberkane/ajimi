package app.ajimi.data.sync

import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Les tâches de synchro respectent la batterie et le réseau, et réessaient après une coupure (AJI-49). */
@RunWith(RobolectricTestRunner::class)
class SyncWorkerTest {
    @Test
    fun onlyANetworkCutIsRetriedAndNotForever() {
        val cut = SyncStatus.Failed(SyncFailure.NETWORK)
        assertTrue(SyncWorker.shouldRetry(cut, attempt = 0))
        assertTrue(SyncWorker.shouldRetry(cut, attempt = SyncWorker.MAX_ATTEMPTS - 1))
        assertFalse(SyncWorker.shouldRetry(cut, attempt = SyncWorker.MAX_ATTEMPTS))

        listOf(SyncFailure.FOLDER, SyncFailure.QUOTA, SyncFailure.REMOVED, SyncFailure.SETUP).forEach {
            assertFalse(SyncWorker.shouldRetry(SyncStatus.Failed(it), attempt = 0), "$it")
        }
        assertFalse(SyncWorker.shouldRetry(SyncStatus.NoTransport, attempt = 0))
        assertFalse(SyncWorker.shouldRetry(SyncStatus.Done(SyncReport(pushed = 0, received = 0, applied = 0, rejected = 0)), attempt = 0))
    }

    @Test
    fun scheduledWorkWaitsForNetworkAndBattery() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        SyncWorker.schedule(context)

        val work = WorkManager.getInstance(context)
        val periodic = work.getWorkInfosForUniqueWork("sync-periodic").get().single()
        assertEquals(NetworkType.CONNECTED, periodic.constraints.requiredNetworkType)
        assertTrue(periodic.constraints.requiresBatteryNotLow())
        assertEquals(SyncWorker.PERIOD_HOURS * 3_600_000, periodic.periodicityInfo?.repeatIntervalMillis)

        val now = work.getWorkInfosForUniqueWork("sync-now").get().single()
        assertEquals(NetworkType.CONNECTED, now.constraints.requiredNetworkType)
        assertFalse(now.constraints.requiresBatteryNotLow())
    }
}
