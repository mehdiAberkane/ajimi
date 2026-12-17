package app.ajimi.sync.firebase

/** Le carnet en ligne et ses téléphones (AJI-72), sous les règles de `firebase/firestore.rules`. */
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
    suspend fun found(memberId: String): Boolean {
        val device = "$root/devices/${account.uid()}"
        val refused = firestore.commit(
            listOf(
                SetDocument(root, mapOf("ownerId" to memberId), serverTime = "createdAt"),
                SetDocument(device, mapOf("memberId" to memberId, "invite" to null, "revokedAt" to null), serverTime = "joinedAt"),
            ),
        )
        if (refused == null) return true
        return try {
            firestore.get(listOf(device), fields = listOf("memberId")).any { it.text("memberId") == memberId }
        } catch (_: AccessRefusedException) {
            false
        }
    }

    /** Les membres qui ont au moins un téléphone relié, sans ceux qui ont été retirés. */
    suspend fun members(): Set<String> {
        val members = mutableSetOf<String>()
        firestore.changes(root, "devices", "joinedAt", after = null, pageSize = FirebaseSyncBackend.PAGE) { device ->
            if (device.time("revokedAt") == null) device.text("memberId")?.let(members::add)
        }
        return members
    }
}
