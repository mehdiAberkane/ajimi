package app.ajimi.data.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Demande une synchro peu après une modification locale, pour que les autres membres la voient vite. */
fun interface SyncTrigger {
    fun requestSoon()
}

@Singleton
class WorkManagerSyncTrigger @Inject constructor(@ApplicationContext private val context: Context) : SyncTrigger {
    override fun requestSoon() = SyncWorker.requestSoon(context)
}
