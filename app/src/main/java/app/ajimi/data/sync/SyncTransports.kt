package app.ajimi.data.sync

import android.content.Context
import androidx.core.net.toUri
import app.ajimi.data.local.PhotoDao
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.FirebaseInvitation
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.SyncBackend
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.folder.FolderSyncBackend
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * @param ownEntriesOnly ce transport refuse qu'on écrive au nom d'un autre membre.
 * @param members les membres reliés à ce transport, ou `null` s'il ne le sait pas.
 * @param onlineBytes la place prise en ligne, photos et instantané du journal, ou `null` si elle n'est pas comptée.
 */
class SyncTransport(
    val backend: SyncBackend,
    val ownEntriesOnly: Boolean,
    val members: (suspend () -> Set<String>)?,
    val onlineBytes: (suspend () -> Long)? = null,
    /** Compacte le journal en ligne (AJI-110) avec les entrées qui comptent encore ; `null` si ce n'est pas à ce téléphone. */
    val compaction: Compaction? = null,
)

/** La compaction du journal en ligne, par le propriétaire (AJI-110). */
fun interface Compaction {
    /**
     * @param refused les entrées reçues que ce téléphone a refusées, à garder pour les autres (AJI-113).
     * @param entries les entrées locales qui comptent encore, lues seulement s'il y a lieu de compacter.
     */
    suspend fun run(refused: Set<String>, entries: suspend () -> List<SyncEnvelope>)
}

/** Le transport choisi sur ce téléphone. */
interface SyncTransports {
    /** @return `null` si aucun n'est configuré. */
    suspend fun current(notebook: NotebookStatus.Configured): SyncTransport?

    /** Prépare Firebase pour ce carnet, sans encore s'en servir. Lève ce que lève [FirebaseLink.found]. */
    suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured)

    /** Entre dans un carnet en ligne, sans encore s'en servir. Lève ce que lève [FirebaseLink.join]. */
    suspend fun joinFirebase(notebookId: String, invitation: FirebaseInvitation, known: KnownEntries?)

    /** Ce téléphone est déjà entré dans ce carnet en ligne. */
    suspend fun isLinkedToFirebase(notebookId: String): Boolean

    /** [FirebaseLink.access] : secret, seulement pour une sauvegarde chiffrée. */
    suspend fun firebaseAccess(notebookId: String): String?

    /** Revient dans un carnet en ligne, sans encore s'en servir. Lève ce que lève [FirebaseLink.recover]. */
    suspend fun recoverFirebase(notebook: NotebookStatus.Configured, access: String, known: KnownEntries?)

    /** Efface le carnet en ligne. Voir [FirebaseLink.erase]. */
    suspend fun eraseFirebase(notebookId: String)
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
        val backend = FolderSyncBackend(safFileStore(context, folder.toUri()), notebook.notebookId)
        return SyncTransport(backend, ownEntriesOnly = false, members = null)
    }

    override suspend fun foundFirebase(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) =
        firebase.found(projectId, apiKey, notebook)

    override suspend fun joinFirebase(notebookId: String, invitation: FirebaseInvitation, known: KnownEntries?) =
        firebase.join(notebookId, invitation, known)

    override suspend fun isLinkedToFirebase(notebookId: String) = firebase.isLinked(notebookId)

    override suspend fun firebaseAccess(notebookId: String) = firebase.access(notebookId)

    override suspend fun recoverFirebase(notebook: NotebookStatus.Configured, access: String, known: KnownEntries?) =
        firebase.recover(notebook, access, known)

    override suspend fun eraseFirebase(notebookId: String) = firebase.erase(notebookId)

    companion object {
        /** Valeur de [MetaKey.SYNC_TRANSPORT] ; absente, c'est le dossier partagé. */
        const val FIREBASE = "firebase"
    }
}
