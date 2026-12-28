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
import app.ajimi.sync.firebase.Device
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/**
 * @param removable ce téléphone-ci ne se retire pas lui-même : il suffit de revenir au dossier.
 * @param seenUntil il a tout lu jusque-là ; `null` s'il ne l'a jamais dit.
 * @param holdsBack les autres ont lu plus loin : les vieux changements restent en ligne à cause de lui (AJI-118).
 * @param silent sans nouvelles depuis [SILENT_AFTER] : il ne sert sans doute plus.
 */
data class DeviceRow(
    val uid: String,
    val joinedAt: Instant,
    val isMe: Boolean,
    val removable: Boolean,
    val seenUntil: Instant? = null,
    val holdsBack: Boolean = false,
    val silent: Boolean = false,
)

/** Un téléphone qui sert se synchronise tout seul bien plus souvent, même pendant des vacances. */
internal val SILENT_AFTER: Duration = Duration.ofDays(30)

/** En dessous, c'est le retard normal d'un téléphone éteint ou sans réseau : inutile d'en parler. */
internal val LATE_AFTER: Duration = Duration.ofDays(2)

/** Le dernier signe de vie connu : ce qu'il a lu, sinon son arrivée dans le carnet. */
private fun Device.lastSign(): Instant = seenUntil ?: joinedAt

/**
 * Les téléphones qui retiennent la compaction, comme la calcule `Snapshots.nextPoint` : ceux qui n'ont jamais dit où ils
 * en sont, sinon le plus en retard. Personne si ce retard est normal.
 */
private fun holdingBack(devices: List<Device>, now: Instant): Set<String> {
    val never = devices.filter { it.seenUntil == null }
    return never.ifEmpty { listOfNotNull(devices.minByOrNull(Device::lastSign)) }
        .filter { it.lastSign() < now - LATE_AFTER }
        .map { it.uid }.toSet()
}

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
internal fun memberDevices(
    online: NotebookDevices,
    members: List<MemberEntity>,
    myMemberId: String,
    now: Instant = Instant.now(),
): List<MemberDevices> {
    val holding = holdingBack(online.devices, now)
    val names = members.associate { it.id to it.name }
    val byMember = online.devices.groupBy { it.memberId }
    val ids = listOf(myMemberId) + (names.keys + byMember.keys - myMemberId - online.removed).sortedBy { names[it]?.lowercase() ?: "￿" }
    return ids.map { id ->
        val mine = online.owner || id == myMemberId
        MemberDevices(
            memberId = id,
            name = names[id]?.takeIf(String::isNotBlank),
            devices = byMember[id].orEmpty().map {
                val isMe = it.uid == online.me
                DeviceRow(
                    uid = it.uid,
                    joinedAt = it.joinedAt,
                    isMe = isMe,
                    removable = mine && !isMe,
                    seenUntil = it.seenUntil,
                    holdsBack = it.uid in holding,
                    silent = !isMe && it.lastSign() < now - SILENT_AFTER,
                )
            },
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
