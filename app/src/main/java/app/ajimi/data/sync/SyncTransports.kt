package app.ajimi.data.sync

import android.content.Context
import androidx.core.net.toUri
import app.ajimi.data.local.PhotoDao
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.folder.FolderSyncBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * @param ownEntriesOnly ce transport refuse qu'on écrive au nom d'un autre membre.
 * @param members les membres reliés à ce transport, ou `null` s'il ne le sait pas.
 */
class SyncTransport(val backend: SyncBackend, val ownEntriesOnly: Boolean, val members: (suspend () -> Set<String>)?)

/** Le transport choisi sur ce téléphone. */
interface SyncTransports {
    /** @return `null` si aucun n'est configuré. */
    suspend fun current(notebook: NotebookStatus.Configured): SyncTransport?

    /** Prépare Firebase pour ce carnet, sans encore s'en servir. Lève ce que lève [FirebaseLink.found]. */
    suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured)
}

class ConfiguredSyncTransports @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val meta: AppMetaRepository,
    private val photos: PhotoDao,
    private val firebase: FirebaseLink,
) : SyncTransports {
    override suspend fun current(notebook: NotebookStatus.Configured): SyncTransport? {
        if (meta.observe(MetaKey.SYNC_TRANSPORT).first() == FIREBASE) {
            return firebase.transport(notebook) { photos.referencedHashes() + photos.removedHashes() }
        }
        val folder = meta.observe(MetaKey.SYNC_FOLDER).first() ?: return null
        val backend = FolderSyncBackend(SafFileStore(context, folder.toUri()), notebook.notebookId)
        return SyncTransport(backend, ownEntriesOnly = false, members = null)
    }

    override suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) =
        firebase.found(projectId, apiKey, notebook)

    companion object {
        /** Valeur de [MetaKey.SYNC_TRANSPORT] ; absente, c'est le dossier partagé. */
        const val FIREBASE = "firebase"
    }
}
