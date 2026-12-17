package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.sync.SyncFailure
import app.ajimi.data.sync.SyncRunner
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.Invitation
import app.ajimi.domain.notebook.MemberName
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Création d'un carnet, ou arrivée dans un carnet existant, par invitation.
 *
 * Le membre reçoit un identifiant tiré au hasard, qui ne dit rien du téléphone ni de la personne :
 * ni contacts, ni compte Google. Il deviendra son compte sur le serveur (option B).
 */
@Singleton
class NotebookSetup @Inject constructor(
    private val meta: AppMetaRepository,
    private val session: NotebookSession,
    private val sync: SyncRunner,
) {
    /** @return faux si [name] n'est pas un nom valide. */
    suspend fun create(name: String): Boolean = start(UuidV7.generate(), name)

    /**
     * @param name sans effet pour un membre déjà dans le carnet : son nom arrive avec la synchro.
     * @return ce qui a empêché, ou `null`. Le nom doit déjà être valide.
     */
    suspend fun join(invitation: Invitation, name: String): SyncFailure? {
        val firebase = invitation.firebase
        if (firebase == null) {
            check(start(invitation.notebookId, name))
            return null
        }
        val clean = if (firebase.newMember) requireNotNull(MemberName.clean(name)) else null
        sync.join(invitation)?.let { return it }
        if (clean != null) {
            session.put(EntityType.MEMBER, firebase.memberId, MemberEntity(firebase.memberId, clean), MemberEntity.serializer())
        }
        sync.run()
        return null
    }

    /** @return faux si [name] n'est pas un nom valide. */
    suspend fun rename(name: String): Boolean {
        val clean = MemberName.clean(name) ?: return false
        session.patch(EntityType.MEMBER, session.memberId(), mapOf("name" to JsonPrimitive(clean)))
        return true
    }

    private suspend fun start(notebookId: String, name: String): Boolean {
        val clean = MemberName.clean(name) ?: return false
        val memberId = UuidV7.generate()
        meta.set(MetaKey.NOTEBOOK_ID, notebookId)
        meta.set(MetaKey.MEMBER_ID, memberId)
        session.put(EntityType.MEMBER, memberId, MemberEntity(memberId, clean), MemberEntity.serializer())
        return true
    }
}
