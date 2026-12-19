package app.ajimi.ui.notebook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.sync.FirebaseLink
import app.ajimi.data.sync.NotebookDevices
import app.ajimi.data.sync.SyncFailure
import app.ajimi.data.sync.SyncRunner
import app.ajimi.data.sync.toSyncFailure
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Instant
import javax.inject.Inject

/** @param removable ce téléphone-ci ne se retire pas lui-même : il suffit de revenir au dossier. */
data class DeviceRow(val uid: String, val joinedAt: Instant, val isMe: Boolean, val removable: Boolean)

/**
 * @param name `null` pour une personne dont le nom n'est pas encore arrivé.
 * @param removable le propriétaire peut retirer cette personne, avec tous ses téléphones (AJI-83).
 */
data class MemberDevices(
    val memberId: String,
    val name: String?,
    val devices: List<DeviceRow>,
    val canInvite: Boolean,
    val removable: Boolean = false,
)

data class DevicesUiState(
    val busy: Boolean = true,
    val failure: SyncFailure? = null,
    val owner: Boolean = false,
    val members: List<MemberDevices> = emptyList(),
    /** L'effacement du carnet en ligne a commencé, sans finir. */
    val closing: Boolean = false,
    /** Le carnet n'est plus en ligne : il n'y a plus rien à gérer ici. */
    val erased: Boolean = false,
    /** Le lien à montrer : il donne accès au carnet, il n'est donc gardé nulle part. */
    val invitation: String? = null,
)

/** Un membre gère ses propres téléphones ; le propriétaire, ceux de tout le monde. Un membre retiré n'apparaît plus. */
internal fun memberDevices(online: NotebookDevices, members: List<MemberEntity>, myMemberId: String): List<MemberDevices> {
    val names = members.associate { it.id to it.name }
    val byMember = online.devices.groupBy { it.memberId }
    val ids = listOf(myMemberId) + (names.keys + byMember.keys - myMemberId - online.removed).sortedBy { names[it]?.lowercase() ?: "￿" }
    return ids.map { id ->
        val mine = online.owner || id == myMemberId
        MemberDevices(
            memberId = id,
            name = names[id]?.takeIf(String::isNotBlank),
            devices = byMember[id].orEmpty().map { DeviceRow(it.uid, it.joinedAt, it.uid == online.me, mine && it.uid != online.me) },
            canInvite = mine,
            removable = online.owner && id != myMemberId,
        )
    }
}

@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val link: FirebaseLink,
    private val runner: SyncRunner,
    private val memberDao: MemberDao,
    private val observeStatus: ObserveNotebookStatus,
) : ViewModel() {
    private val mutable = MutableStateFlow(DevicesUiState())
    val state: StateFlow<DevicesUiState> = mutable.asStateFlow()

    init {
        refresh()
    }

    fun refresh() = act { load(it) }

    fun invite(memberId: String) = act { notebook -> show(notebook, memberId, newMember = false) }

    /** Son identifiant est choisi ici : l'invitation ne vaut que pour lui. */
    fun inviteSomeoneNew() = act { notebook -> show(notebook, UuidV7.generate(), newMember = true) }

    fun remove(uid: String) = act {
        link.remove(it.notebookId, uid)
        load(it)
    }

    fun removeMember(memberId: String) = act {
        link.removeMember(it.notebookId, memberId)
        load(it)
    }

    /** Efface le carnet de Firebase, ou finit de le faire. */
    fun erase() {
        mutable.update { it.copy(busy = true, failure = null) }
        viewModelScope.launch {
            val failure = runner.eraseOnline()
            if (failure == null) {
                mutable.value = DevicesUiState(busy = false, erased = true)
                return@launch
            }
            // Commencé, l'écran propose de finir.
            (observeStatus().first() as? NotebookStatus.Configured)?.let { runCatching { load(it) } }
            mutable.update { it.copy(busy = false, failure = failure) }
        }
    }

    fun closeInvitation() {
        mutable.update { it.copy(invitation = null) }
        // Le téléphone invité est peut-être déjà entré.
        refresh()
    }

    private suspend fun show(notebook: NotebookStatus.Configured, memberId: String, newMember: Boolean) {
        val invitation = link.invite(notebook.notebookId, memberId, newMember).link()
        mutable.update { it.copy(invitation = invitation) }
    }

    private suspend fun load(notebook: NotebookStatus.Configured) {
        val online = link.devices(notebook.notebookId)
        val members = if (online.closing) {
            emptyList()
        } else {
            memberDevices(online, memberDao.observeActive().first(), notebook.memberId)
        }
        mutable.update { it.copy(owner = online.owner, members = members, closing = online.closing) }
    }

    private fun act(block: suspend (NotebookStatus.Configured) -> Unit) {
        mutable.update { it.copy(busy = true, failure = null) }
        viewModelScope.launch {
            val failure = try {
                (observeStatus().first() as? NotebookStatus.Configured)?.let { block(it) }
                null
            } catch (e: IOException) {
                e.toSyncFailure(SyncFailure.NETWORK)
            }
            mutable.update { it.copy(busy = false, failure = failure) }
        }
    }
}
