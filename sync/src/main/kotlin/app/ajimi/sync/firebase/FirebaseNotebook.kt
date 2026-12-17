package app.ajimi.sync.firebase

import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.Base64

/** Un téléphone inscrit dans le carnet en ligne : un compte anonyme, au nom d'un membre. */
data class Device(val uid: String, val memberId: String, val joinedAt: Instant)

/** Le carnet en ligne et ses téléphones (AJI-72, AJI-80), sous les règles de `firebase/firestore.rules`. */
class FirebaseNotebook internal constructor(
    private val notebookId: String,
    private val account: TokenSource,
    private val firestore: Firestore,
) {
    constructor(config: FirebaseConfig, notebookId: String, account: TokenSource, http: FirebaseHttp = UrlConnectionFirebaseHttp) :
        this(notebookId, account, Firestore(config, account, http))

    private val root = "notebooks/$notebookId"

    /**
     * Crée le carnet en ligne, avec ce téléphone pour premier appareil et [memberId] pour propriétaire. Sans effet si
     * c'est déjà fait, par exemple quand la réponse d'un premier essai s'est perdue.
     *
     * @return faux si c'est refusé : carnet pas encore autorisé dans la console, ou déjà créé par un autre téléphone.
     */
    suspend fun found(memberId: String): Boolean = enter(
        memberId,
        invite = null,
        SetDocument(root, mapOf("ownerId" to memberId), serverTime = "createdAt"),
    )

    /**
     * Inscrit ce téléphone au nom de [memberId] avec une invitation, qui ne servira plus. Sans effet s'il l'est déjà.
     *
     * @return faux si c'est refusé : invitation périmée, déjà utilisée, ou faite par un téléphone retiré depuis.
     */
    suspend fun join(memberId: String, code: String): Boolean = enter(
        memberId,
        invite = code,
        UpdateDocument("$root/invites/$code", mapOf("usedBy" to account.uid())),
    )

    private suspend fun enter(memberId: String, invite: String?, with: DocumentWrite): Boolean {
        val device = "$root/devices/${account.uid()}"
        val fields = mapOf("memberId" to memberId, "invite" to invite, "revokedAt" to null)
        if (firestore.commit(listOf(with, SetDocument(device, fields, serverTime = "joinedAt"))) == null) return true
        return try {
            firestore.get(listOf(device), fields = listOf("memberId")).any { it.text("memberId") == memberId }
        } catch (_: AccessRefusedException) {
            false
        }
    }

    suspend fun ownerId(): String? = firestore.get(listOf(root), fields = listOf("ownerId")).firstOrNull()?.text("ownerId")

    /** Les téléphones du carnet, du plus ancien au plus récent, sans ceux qui ont été retirés. */
    suspend fun devices(): List<Device> {
        val devices = mutableListOf<Device>()
        eachDevice { document ->
            val memberId = document.text("memberId")
            val joinedAt = document.time("joinedAt")
            if (memberId != null && joinedAt != null && document.time("revokedAt") == null) {
                devices += Device(document.id, memberId, joinedAt)
            }
        }
        return devices
    }

    /** @return l'heure du serveur. */
    private suspend fun eachDevice(block: (Document) -> Unit): Instant =
        firestore.changes(root, "devices", "joinedAt", after = null, pageSize = FirebaseSyncBackend.PAGE, onEach = block)

    /** Les membres qui ont au moins un téléphone relié. */
    suspend fun members(): Set<String> = devices().map { it.memberId }.toSet()

    /**
     * Une invitation au nom de [memberId], valable une fois et un jour. @return son code.
     * @throws AccessRefusedException si ce téléphone n'a pas le droit d'inviter ce membre.
     */
    suspend fun invite(memberId: String, now: Instant = Instant.now()): String {
        val code = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(CODE_BYTES).also(SecureRandom()::nextBytes))
        if (put(code, memberId, now)) return code
        // Un téléphone mal réglé demande une fin trop lointaine ou déjà passée : on recommence à l'heure du serveur.
        if (!put(code, memberId, eachDevice {})) throw AccessRefusedException()
        return code
    }

    private suspend fun put(code: String, memberId: String, now: Instant): Boolean {
        val fields = mapOf("memberId" to memberId, "createdBy" to account.uid(), "expiresAt" to now + INVITE_LIFE, "usedBy" to null)
        return firestore.commit(listOf(SetDocument("$root/invites/$code", fields))) == null
    }

    /**
     * Retire un téléphone, pour de bon. Il garde ce qu'il a déjà reçu, mais n'a plus accès au carnet en ligne.
     * @throws AccessRefusedException si ce téléphone n'en a pas le droit.
     */
    suspend fun remove(uid: String) {
        val device = "$root/devices/$uid"
        val refused = firestore.commit(listOf(UpdateDocument(device, emptyMap(), serverTime = "revokedAt")))
        // Refusé aussi s'il est déjà retiré : c'est ce qu'on voulait.
        if (refused != null && devices().any { it.uid == uid }) throw AccessRefusedException()
    }

    private companion object {
        /** 128 bits tirés au hasard, en 22 caractères. */
        const val CODE_BYTES = 16

        /** Un peu moins que le jour permis par les règles : le téléphone n'est jamais tout à fait à l'heure. */
        val INVITE_LIFE: Duration = Duration.ofMinutes(24 * 60 - 5)
    }
}
