package app.ajimi.sync.firebase

import app.ajimi.sync.http.SafeHttp
import java.io.IOException

/** @param date l'heure du serveur, en millisecondes, ou `null` s'il ne l'a pas donnée. */
class HttpReply(val status: Int, val body: String, val date: Long?)

/** Une demande POST. Toute l'API utilisée ici passe par là. @throws IOException si le réseau manque. */
fun interface FirebaseHttp {
    suspend fun post(url: String, contentType: String, token: String?, body: String): HttpReply
}

/** Les garde-fous sont ceux de [SafeHttp]. */
object UrlConnectionFirebaseHttp : FirebaseHttp {
    private const val MAX_RESPONSE_BYTES = 32L * 1024 * 1024
    private const val READ_TIMEOUT_MILLIS = 60_000

    override suspend fun post(url: String, contentType: String, token: String?, body: String): HttpReply =
        send(SafeHttp.https, url, contentType, token, body)

    /** Vers l'émulateur des tests, sur cette machine. */
    internal suspend fun send(url: String, contentType: String, token: String?, body: String): HttpReply =
        send(SafeHttp.local, url, contentType, token, body)

    private suspend fun send(http: SafeHttp, url: String, contentType: String, token: String?, body: String): HttpReply {
        val headers = buildMap {
            put("Content-Type", contentType)
            token?.let { put("Authorization", "Bearer $it") }
        }
        val reply = http.send(url, headers, body, MAX_RESPONSE_BYTES, READ_TIMEOUT_MILLIS)
        return HttpReply(reply.status, reply.body, reply.date)
    }
}
