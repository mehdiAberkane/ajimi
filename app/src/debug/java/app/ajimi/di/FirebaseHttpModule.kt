package app.ajimi.di

import app.ajimi.sync.firebase.FirebaseHttp
import app.ajimi.sync.firebase.HttpReply
import app.ajimi.sync.firebase.UrlConnectionFirebaseHttp
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.UUID

@Module
@InstallIn(SingletonComponent::class)
object FirebaseHttpModule {
    @Provides
    fun firebaseHttp(): FirebaseHttp = EmulatorFirebaseHttp("http://127.0.0.1:8185/")
}

/**
 * Version de test seulement : le projet « demo-ajimi » mène à l'émulateur Firestore de l'ordinateur
 * (`tools/firestore-emulator.sh`), après `adb reverse tcp:8185 tcp:8185`. Les autres projets mènent au vrai Firebase.
 *
 * La clé d'API choisit donc le projet pour les comptes, que l'émulateur Firestore ne gère pas : on les imite ici.
 */
internal class EmulatorFirebaseHttp(private val emulator: String) : FirebaseHttp {
    override suspend fun post(url: String, contentType: String, token: String?, body: String): HttpReply = when {
        url.endsWith("?key=$API_KEY") -> account(body)
        url.startsWith("${GOOGLE}v1/projects/$PROJECT/") -> send(url.replace(GOOGLE, emulator), contentType, token, body)
        else -> UrlConnectionFirebaseHttp.post(url, contentType, token, body)
    }

    private fun account(body: String): HttpReply {
        val uid = body.substringAfter("refresh_token=", "").substringAfterLast('=').ifEmpty { UUID.randomUUID().toString() }
        val now = System.currentTimeMillis() / 1000
        val claims = """{"iss":"https://securetoken.google.com/$PROJECT","aud":"$PROJECT","sub":"$uid","user_id":"$uid",""" +
            """"iat":$now,"auth_time":$now,"exp":${now + 3600},"firebase":{"sign_in_provider":"anonymous"}}"""
        fun part(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.encodeToByteArray())
        val token = part("""{"alg":"none","typ":"JWT"}""") + "." + part(claims) + "."
        val reply = """{"idToken":"$token","refreshToken":"$uid","expiresIn":"3600","localId":"$uid",""" +
            """"id_token":"$token","refresh_token":"$uid","expires_in":"3600","user_id":"$uid"}"""
        return HttpReply(200, reply, null)
    }

    private suspend fun send(url: String, contentType: String, token: String?, body: String) = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Content-Type", contentType)
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        connection.outputStream.use { it.write(body.encodeToByteArray()) }
        val status = connection.responseCode
        val stream = if (status < 400) connection.inputStream else connection.errorStream
        HttpReply(status, stream?.use { it.readBytes().decodeToString() }.orEmpty(), connection.date.takeIf { it > 0 })
    }

    companion object {
        const val PROJECT = "demo-ajimi"
        const val API_KEY = "demo-ajimi-cle-de-test"
        private const val GOOGLE = "https://firestore.googleapis.com/"
    }
}
