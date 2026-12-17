package app.ajimi.sync.firebase

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/** Le compte au nom duquel on parle à Firestore. */
interface TokenSource {
    suspend fun uid(): String

    /** Un jeton valable. [rejected] : celui que le serveur vient de refuser, à ne pas rendre. */
    suspend fun token(rejected: String? = null): String
}

/**
 * Le compte anonyme de ce téléphone : ni e-mail, ni mot de passe. Il ne sert qu'à être reconnu par les règles d'accès.
 *
 * Le compte est l'appareil inscrit dans le carnet. S'il se perd, on n'en recrée donc jamais un en silence : le nouveau
 * n'aurait accès à rien ([AccountLostException]).
 *
 * @param store garde de quoi se reconnecter : qui le lit peut se faire passer pour ce téléphone.
 * @param nanos une horloge qui ne change pas quand on règle l'heure du téléphone.
 */
class FirebaseAccount(
    private val config: FirebaseConfig,
    private val store: TextStore,
    private val http: FirebaseHttp = UrlConnectionFirebaseHttp,
    private val nanos: () -> Long = System::nanoTime,
) : TokenSource {
    @Serializable
    private data class Saved(val projectId: String, val uid: String, val refreshToken: String)

    private class Session(val token: String, val start: Long, val lifeSeconds: Long)

    private val mutex = Mutex()
    private var session: Session? = null

    suspend fun exists(): Boolean = mutex.withLock { saved() != null }

    /**
     * Crée le compte s'il n'existe pas encore. @return son identifiant.
     * @param replace en crée un autre à sa place : l'ancien, retiré du carnet, ne peut pas y revenir.
     */
    suspend fun create(replace: Boolean = false): String = mutex.withLock {
        if (!replace) saved()?.let { return it.uid }
        val start = nanos()
        val reply = http.post("$SIGN_UP?key=${config.apiKey}", JSON_TYPE, null, """{"returnSecureToken":true}""")
        if (reply.status != 200) throw failure(reply)
        val answer = parse(reply)
        val saved = Saved(config.projectId, answer.required("localId"), answer.required("refreshToken"))
        // Avant tout usage : un compte inscrit dans le carnet puis oublié ne se retrouve pas.
        store.save(Json.encodeToString(Saved.serializer(), saved))
        session = Session(answer.required("idToken"), start, answer.required("expiresIn").toLongOrNull() ?: 0)
        saved.uid
    }

    override suspend fun uid(): String = mutex.withLock { saved()?.uid ?: throw AccountLostException() }

    override suspend fun token(rejected: String?): String = mutex.withLock {
        session?.takeIf { it.token != rejected && isFresh(it) }?.let { return it.token }
        val saved = saved() ?: throw AccountLostException()
        val start = nanos()
        val form = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(saved.refreshToken, "UTF-8")
        val reply = http.post("$REFRESH?key=${config.apiKey}", "application/x-www-form-urlencoded", null, form)
        if (reply.status != 200) throw failure(reply)
        val answer = parse(reply)
        if (answer.required("user_id") != saved.uid) throw AccountLostException()
        val refreshToken = answer.required("refresh_token")
        if (refreshToken != saved.refreshToken) {
            store.save(Json.encodeToString(Saved.serializer(), saved.copy(refreshToken = refreshToken)))
        }
        answer.required("id_token").also { session = Session(it, start, answer.required("expires_in").toLongOrNull() ?: 0) }
    }

    private suspend fun saved(): Saved? = store.load()
        ?.let { text -> runCatching { Json.decodeFromString(Saved.serializer(), text) }.getOrNull() }
        ?.takeIf { it.projectId == config.projectId }

    /** Renouvelé cinq minutes avant la fin, pour qu'il ne s'éteigne pas au milieu d'un envoi. */
    private fun isFresh(session: Session) = (nanos() - session.start) / 1_000_000_000 < session.lifeSeconds - 300

    private fun parse(reply: HttpReply): JsonObject = runCatching { Json.parseToJsonElement(reply.body).jsonObject }.getOrNull()
        ?: throw FirebaseUnavailableException("réponse illisible")

    private fun JsonObject.required(name: String): String = runCatching { this[name]?.jsonPrimitive?.content }.getOrNull()
        ?: throw FirebaseUnavailableException("réponse incomplète")

    private fun failure(reply: HttpReply): FirebaseException {
        val reason = runCatching {
            Json.parseToJsonElement(reply.body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
        }.getOrNull().orEmpty()
        return when {
            reply.status == 429 || "QUOTA_EXCEEDED" in reason || "TOO_MANY_ATTEMPTS" in reason -> QuotaReachedException()
            LOST.any { it in reason } -> AccountLostException()
            reply.status in 400..499 -> SetupRefusedException()
            else -> FirebaseUnavailableException("connexion refusée (${reply.status})")
        }
    }

    private companion object {
        const val SIGN_UP = "https://identitytoolkit.googleapis.com/v1/accounts:signUp"
        const val REFRESH = "https://securetoken.googleapis.com/v1/token"
        const val JSON_TYPE = "application/json"
        val LOST = listOf("USER_NOT_FOUND", "USER_DISABLED", "INVALID_REFRESH_TOKEN", "TOKEN_EXPIRED")
    }
}
