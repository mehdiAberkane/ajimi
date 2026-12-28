package app.ajimi.data.sync

import android.content.Context
import app.ajimi.data.places.KeystoreSecretBox
import app.ajimi.data.places.SecretBox
import app.ajimi.domain.notebook.FirebaseInvitation
import app.ajimi.domain.notebook.Invitation
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NotebookCipher
import app.ajimi.sync.crypto.NotebookKey
import app.ajimi.sync.firebase.AccessRefusedException
import app.ajimi.sync.firebase.AccountLostException
import app.ajimi.sync.firebase.Device
import app.ajimi.sync.firebase.FirebaseAccount
import app.ajimi.sync.firebase.FirebaseConfig
import app.ajimi.sync.firebase.FirebaseHttp
import app.ajimi.sync.firebase.FirebaseNotebook
import app.ajimi.sync.firebase.FirebaseSyncBackend
import app.ajimi.sync.firebase.SnapshotMemory
import app.ajimi.sync.firebase.TextStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

/** Le carnet en ligne n'a pas pu être créé : pas autorisé dans la console, ou déjà créé par un autre téléphone. */
class NotebookNotAllowedException : IOException("Carnet refusé par Firebase")

/** L'invitation est périmée, déjà utilisée, ou faite par un téléphone retiré depuis. */
class InvitationRefusedException : IOException("Invitation refusée par Firebase")

/** La clé de l'invitation n'ouvre pas le carnet, ou n'est pas celle que ce téléphone a déjà. */
class WrongKeyException : IOException("La clé n'est pas celle du carnet")

/** Ce téléphone est relié à un projet Firebase, et l'invitation en désigne un autre. */
class OtherProjectException : IOException("Autre projet Firebase")

/** Le carnet en ligne n'a aucune des entrées que ce téléphone connaît : rien ne prouve que c'est le sien. */
class UnprovenNotebookException : IOException("Carnet en ligne sans entrée connue")

/** Ce que ce téléphone sait déjà du carnet : une entrée reçue en ligne y est, à l'identique. */
fun interface KnownEntries {
    suspend fun has(envelope: SyncEnvelope): Boolean
}

/** L'effacement du carnet en ligne a commencé : il n'y a plus rien à y lire ni à y envoyer. */
class NotebookClosingException : IOException("Carnet en ligne en cours d'effacement")

/**
 * De quoi revenir au carnet en ligne sans invitation, pour la sauvegarde chiffrée (AJI-81).
 * @param account le compte de ce téléphone. Il ne vaut plus rien une fois ce téléphone retiré du carnet.
 */
@Serializable
private data class OnlineAccess(val projectId: String, val apiKey: String, val key: String, val account: String) {
    override fun toString(): String = "OnlineAccess(secret)"
}

/** @param me le compte de ce téléphone. @param owner ce téléphone est celui du propriétaire : il invite et retire qui il veut.
 * @param removed les membres retirés du carnet, avec tous leurs téléphones (AJI-83).
 * @param closing l'effacement du carnet en ligne a commencé, et reste à finir. */
data class NotebookDevices(
    val me: String,
    val owner: Boolean,
    val devices: List<Device>,
    val closing: Boolean = false,
    val removed: Set<String> = emptySet(),
)

/**
 * Ce qui relie ce téléphone à Firebase (AJI-72, AJI-80) : le projet, le compte anonyme et la clé du carnet.
 *
 * Gardés dans le stockage privé de l'app, comme le carnet lui-même ; le compte et la clé y sont chiffrés par une clé de
 * l'Android Keystore ([SealedTextStore]). Ils n'en sortent que dans une sauvegarde chiffrée
 * ([access]). Ils restent là après un retour au dossier : le compte et la clé ne se recréent pas.
 */
@Singleton
class FirebaseLink(context: Context, private val http: FirebaseHttp, private val box: SecretBox) {
    @Inject constructor(@ApplicationContext context: Context, http: FirebaseHttp) : this(context, http, KeystoreSecretBox("ajimi-firebase"))

    /**
     * @param owner le membre de ce téléphone est le propriétaire du carnet.
     * @param closing ce téléphone a commencé à effacer le carnet en ligne.
     */
    @Serializable
    private data class SavedLink(
        val projectId: String,
        val apiKey: String,
        val notebookId: String,
        val owner: Boolean,
        val closing: Boolean = false,
    ) {
        fun config() = FirebaseConfig(projectId, apiKey)
    }

    private val dir = File(context.noBackupFilesDir, "firebase")
    private val savedLink = store("config")
    private val mutex = Mutex()
    private var account: Pair<FirebaseConfig, FirebaseAccount>? = null

    /** Ce téléphone est déjà entré dans ce carnet en ligne : pour y revenir, il n'y a rien à saisir. */
    suspend fun isLinked(notebookId: String): Boolean = link(notebookId) != null && key(notebookId) != null

    /**
     * Crée le carnet en ligne depuis ce téléphone. Peut être refait sans risque après une coupure.
     * @throws IllegalArgumentException si [projectId] ou [apiKey] n'ont pas la bonne forme.
     * @throws NotebookNotAllowedException si Firebase refuse ce carnet.
     * @throws AccountLostException si ce téléphone avait une clé qui ne s'ouvre plus : une autre couperait le carnet en deux.
     */
    suspend fun found(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) {
        val config = FirebaseConfig(projectId.trim(), apiKey.trim())
        if (keyStore(notebook.notebookId).isLost()) throw AccountLostException()
        val account = account(config).also { it.create() }
        // La clé d'abord : un carnet en ligne dont la clé se serait perdue ne servirait à rien.
        if (key(notebook.notebookId) == null) keyStore(notebook.notebookId).save(NotebookKey.generate().encode())
        val online = FirebaseNotebook(config, notebook.notebookId, account, http)
        if (!online.found(notebook.memberId)) throw NotebookNotAllowedException()
        save(config, notebook, online)
    }

    /**
     * Entre dans un carnet en ligne avec une invitation. Peut être refait avec la même après une coupure.
     * Rien n'est gardé tant que la clé reçue n'a pas ouvert une entrée du carnet.
     *
     * Un lien peut venir de n'importe qui, qui aurait monté son propre projet avec ce carnet (AJI-82). Il ne peut donc
     * pas changer le projet d'un téléphone relié, ni sa clé ; et un téléphone qui a déjà des entrées ([known]) n'entre
     * que dans un carnet en ligne où il en retrouve une, ouverte par la clé reçue.
     *
     * @param known ce que ce téléphone a déjà, ou `null` s'il n'a encore rien.
     * @throws IllegalArgumentException si l'invitation est mal formée.
     * @throws InvitationRefusedException si Firebase la refuse.
     * @throws WrongKeyException si sa clé n'est pas la bonne.
     * @throws OtherProjectException si ce téléphone est relié à un autre projet.
     * @throws UnprovenNotebookException si [known] ne retrouve rien en ligne, alors que la clé ouvre le journal (ou qu'il est vide).
     */
    suspend fun join(notebookId: String, invitation: FirebaseInvitation, known: KnownEntries? = null) {
        val config = FirebaseConfig(invitation.projectId, invitation.apiKey)
        val key = requireNotNull(NotebookKey.parse(invitation.key)) { "Clé de carnet invalide" }
        link(notebookId)?.let { if (it.projectId != config.projectId) throw OtherProjectException() }
        // La clé d'un carnet ne change jamais : elle reste ici même revenu au dossier.
        key(notebookId)?.let { if (it != key) throw WrongKeyException() }

        val account = account(config)
        val online = FirebaseNotebook(config, notebookId, account, http)
        val hadAccount = account.exists()
        account.create()
        val joined = try {
            online.join(invitation.memberId, invitation.code)
        } catch (e: AccountLostException) {
            if (!hadAccount) throw e
            false
        }
        if (!joined) {
            // Un téléphone retiré l'est pour de bon : il revient sous un autre compte.
            if (hadAccount) account.create(replace = true)
            if (!hadAccount || !online.join(invitation.memberId, invitation.code)) throw InvitationRefusedException()
        }
        val backend = backend(config, notebookId, key, account) { emptyList() }
        if (known != null) {
            // Rien d'ouvert du tout : la clé n'est pas la bonne. Ouvert mais inconnu, ou vide : un autre carnet.
            if (!backend.proves { known.has(it) }) throw if (backend.opensJournal()) UnprovenNotebookException() else WrongKeyException()
        } else if (!backend.opensJournal()) {
            throw WrongKeyException()
        }
        keyStore(notebookId).save(key.encode())
        save(config, NotebookStatus.Configured(notebookId, invitation.memberId), online)
    }

    /** De quoi revenir sans invitation ([recover]), ou `null` si ce téléphone n'est pas relié. Secret. */
    suspend fun access(notebookId: String): String? {
        val link = link(notebookId)?.takeUnless { it.closing } ?: return null
        val access = OnlineAccess(
            link.projectId,
            link.apiKey,
            key = key(notebookId)?.encode() ?: return null,
            account = accountStore(link.projectId).load() ?: return null,
        )
        return Json.encodeToString(OnlineAccess.serializer(), access)
    }

    /**
     * Revient dans le carnet en ligne avec ce qu'un autre téléphone du même membre avait mis dans sa sauvegarde.
     * Ce téléphone-ci s'inscrit à son propre nom : l'ancien peut ensuite être retiré sans le couper.
     *
     * @throws IllegalArgumentException si [access] est illisible.
     * @throws app.ajimi.sync.firebase.AccessRefusedException si l'ancien téléphone a été retiré du carnet.
     * Lève aussi ce que lève [join] : une sauvegarde peut être forgée.
     */
    suspend fun recover(notebook: NotebookStatus.Configured, access: String, known: KnownEntries?) {
        val saved = Json.decodeFromString(OnlineAccess.serializer(), access)
        val config = FirebaseConfig(saved.projectId, saved.apiKey)
        val old = FirebaseAccount(config, MemoryTextStore(saved.account), http)
        val code = FirebaseNotebook(config, notebook.notebookId, old, http).invite(notebook.memberId)
        val invitation = FirebaseInvitation(notebook.memberId, code, saved.key, saved.projectId, saved.apiKey, newMember = false)
        join(notebook.notebookId, invitation, known)
    }

    /**
     * Efface le carnet en ligne, pour tous ses téléphones. Le contenu de celui-ci ne bouge pas.
     * Interrompu, il se reprend en recommençant ; d'ici là, la synchro de ce téléphone s'arrête ([NotebookClosingException]).
     */
    suspend fun erase(notebookId: String) {
        val link = requireLink(notebookId)
        val online = online(link, notebookId)
        if (!link.closing) {
            online.close()
            save(link.copy(closing = true))
        }
        try {
            online.erase(snapshotMemory(link.projectId, notebookId).started())
        } catch (e: AccessRefusedException) {
            // En reprenant : tout était déjà parti, seule la dernière réponse s'était perdue.
            if (!link.closing) throw e
        }
        photoMemory(link.projectId, notebookId).save("")
        snapshotMemory(link.projectId, notebookId).clear()
        savedLink.save("")
    }

    /** @param knownPhotos les empreintes de toutes les photos que le carnet connaît, retirées comprises. */
    suspend fun transport(notebook: NotebookStatus.Configured, knownPhotos: suspend () -> Collection<String>): SyncTransport {
        val link = requireLink(notebook.notebookId)
        if (link.closing) throw NotebookClosingException()
        val account = account(link.config())
        val backend = backend(link.config(), notebook.notebookId, requireKey(notebook.notebookId), account, knownPhotos)
        return SyncTransport(
            backend = backend,
            // Le propriétaire envoie tout ce qu'il connaît : un membre qui n'a plus de téléphone ne le fera pas.
            ownEntriesOnly = !link.owner,
            members = { members(link, notebook.notebookId) },
            onlineBytes = backend::onlineBytes,
            compaction = if (link.owner) Compaction { refused, entries -> compact(backend, refused, entries) } else null,
        )
    }

    /**
     * Un instantané jusqu'où tous les téléphones ont lu, puis l'effacement en ligne de ce qu'il couvre, un peu à
     * chaque fois pour ménager le quota gratuit (AJI-110).
     */
    private suspend fun compact(backend: FirebaseSyncBackend, refused: Set<String>, entries: suspend () -> List<SyncEnvelope>) {
        backend.tidySnapshots()
        backend.compactionPoint()?.let { point -> backend.publishSnapshot(entries(), point, refused) }
        repeat(PURGE_ROUNDS) { if (backend.purgeCovered(PURGE_PAGE) < PURGE_PAGE) return }
    }

    /** Les membres qui ont un téléphone en ligne, relus au plus une fois par jour (AJI-95) : une lecture par téléphone. */
    private val knownMembers = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Set<String>>>()

    private suspend fun members(link: SavedLink, notebookId: String, now: Long = System.currentTimeMillis()): Set<String> {
        knownMembers[notebookId]?.let { (at, members) -> if (now - at in 0 until MEMBERS_MAX_AGE_MILLIS) return members }
        return online(link, notebookId).members().also { knownMembers[notebookId] = now to it }
    }

    suspend fun devices(notebookId: String): NotebookDevices {
        val link = requireLink(notebookId)
        val me = account(link.config()).uid()
        if (link.closing) return NotebookDevices(me, link.owner, emptyList(), closing = true)
        val online = online(link, notebookId)
        val devices = online.devices()
        // L'écran des téléphones vient de tout relire : la synchro s'en sert aussitôt.
        knownMembers[notebookId] = System.currentTimeMillis() to devices.map { it.memberId }.toSet()
        return NotebookDevices(me, link.owner, devices, removed = online.removedMembers())
    }

    suspend fun remove(notebookId: String, uid: String) =
        online(requireLink(notebookId), notebookId).remove(uid).also { knownMembers.remove(notebookId) }

    /** Retire un membre et tous ses téléphones, pour de bon. Le propriétaire seulement. */
    suspend fun removeMember(notebookId: String, memberId: String) =
        online(requireLink(notebookId), notebookId).removeMember(memberId).also { knownMembers.remove(notebookId) }

    /** Invite un téléphone au nom de [memberId]. */
    suspend fun invite(notebookId: String, memberId: String, newMember: Boolean): Invitation {
        val link = requireLink(notebookId)
        val key = requireKey(notebookId)
        val code = online(link, notebookId).invite(memberId)
        return Invitation(notebookId, FirebaseInvitation(memberId, code, key.encode(), link.projectId, link.apiKey, newMember))
    }

    private fun backend(
        config: FirebaseConfig,
        notebookId: String,
        key: NotebookKey,
        account: FirebaseAccount,
        knownPhotos: suspend () -> Collection<String>,
    ): FirebaseSyncBackend {
        val photoMemory = photoMemory(config.projectId, notebookId)
        val snapshotMemory = snapshotMemory(config.projectId, notebookId)
        val cipher = NotebookCipher(key, notebookId)
        return FirebaseSyncBackend(config, notebookId, cipher, account, photoMemory, snapshotMemory, knownPhotos, http)
    }

    private fun photoMemory(projectId: String, notebookId: String) = store("photos-$projectId-$notebookId")

    private fun snapshotMemory(projectId: String, notebookId: String) = SnapshotMemory(store("snapshots-$projectId-$notebookId"))

    private fun accountStore(projectId: String) = SealedTextStore(store("account-$projectId"), box)

    private suspend fun online(link: SavedLink, notebookId: String) =
        FirebaseNotebook(link.config(), notebookId, account(link.config()), http)

    private suspend fun save(config: FirebaseConfig, notebook: NotebookStatus.Configured, online: FirebaseNotebook) {
        save(SavedLink(config.projectId, config.apiKey, notebook.notebookId, owner = online.ownerId() == notebook.memberId))
    }

    private suspend fun save(link: SavedLink) = savedLink.save(Json.encodeToString(SavedLink.serializer(), link))

    private suspend fun link(notebookId: String): SavedLink? = savedLink.load()
        ?.let { text -> runCatching { Json.decodeFromString(SavedLink.serializer(), text).also { it.config() } }.getOrNull() }
        ?.takeIf { it.notebookId == notebookId }

    private suspend fun requireLink(notebookId: String) = link(notebookId) ?: throw AccountLostException()

    private suspend fun requireKey(notebookId: String) = key(notebookId) ?: throw AccountLostException()

    /** Le même objet d'une demande à l'autre : son jeton sert une heure. */
    private suspend fun account(config: FirebaseConfig): FirebaseAccount = mutex.withLock {
        account?.takeIf { it.first == config }?.second
            ?: FirebaseAccount(config, accountStore(config.projectId), http).also { account = config to it }
    }

    private suspend fun key(notebookId: String): NotebookKey? = keyStore(notebookId).load()?.let(NotebookKey::parse)

    private fun keyStore(notebookId: String) = SealedTextStore(store("key-$notebookId"), box)

    private fun store(name: String): TextStore = FileTextStore(File(dir, name))
}

private class MemoryTextStore(private var text: String) : TextStore {
    override suspend fun load(): String = text
    override suspend fun save(value: String) {
        text = value
    }
}

/** Un texte dans un fichier, remplacé d'un coup : une coupure laisse l'ancien ou le nouveau, jamais un morceau. */
class FileTextStore(private val file: File) : TextStore {
    override suspend fun load(): String? = withContext(Dispatchers.IO) { file.takeIf { it.isFile }?.readText() }

    override suspend fun save(value: String) {
        withContext(Dispatchers.IO) {
            val dir = file.parentFile!!.also { it.mkdirs() }
            val temp = File(dir, ".${file.name}.tmp")
            temp.outputStream().use {
                it.write(value.encodeToByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/** Combien de temps la liste des membres en ligne reste bonne (AJI-95). */
private const val MEMBERS_MAX_AGE_MILLIS = 24L * 60 * 60 * 1000

/** Au plus 2 000 entrées effacées en ligne par jour : autant de lectures et d'effacements, loin des quotas gratuits. */
private const val PURGE_PAGE = 500
private const val PURGE_ROUNDS = 4
