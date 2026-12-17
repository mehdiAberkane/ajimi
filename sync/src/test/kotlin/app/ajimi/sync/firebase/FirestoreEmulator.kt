package app.ajimi.sync.firebase

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.util.Base64

/** Une heure posée par le serveur au moment de l'écriture. */
object ServerTime

/** Une écriture : [fields] posés sur [path], ou le document effacé si [fields] est nul. */
data class Write(val path: String, val fields: Map<String, Any?>?, val merge: Boolean = false)

/** Petit client REST de l'émulateur Firestore : de quoi jouer les règles avec n'importe quel compte. */
class FirestoreEmulator {
    val host = checkNotNull(System.getenv("FIRESTORE_EMULATOR_HOST")) {
        "Émulateur absent : lancer tools/firestore-emulator.sh ./gradlew :sync:firestoreTest"
    }
    private val http = HttpClient.newHttpClient()

    /** Les demandes du compte [uid] ; `null` pour quelqu'un sans compte. */
    fun client(uid: String?) = Client(uid?.let(::unsignedToken))

    /** Passe outre les règles, comme la console Firebase. */
    val console = Client("owner")

    inner class Client(private val token: String?) {
        fun commit(vararg writes: Write): Int {
            val body = buildJsonObject { put("writes", JsonArray(writes.map(::encode))) }
            return send("POST", "$DOCUMENTS:commit", body).statusCode()
        }

        fun get(path: String): Int = send("GET", "$DOCUMENTS/$path").statusCode()

        fun list(path: String): Int = send("GET", "$DOCUMENTS/$path").statusCode()

        /** Les documents sous [path], à tous les niveaux. */
        fun below(path: String): List<String> {
            val query = """{"structuredQuery":{"from":[{"allDescendants":true}]}}"""
            val rows = Json.parseToJsonElement(
                send("POST", "$DOCUMENTS/$path:runQuery", Json.parseToJsonElement(query)).body(),
            ) as JsonArray
            return rows.mapNotNull {
                it.jsonObject["document"]?.jsonObject?.get("name")?.jsonPrimitive?.content?.removePrefix("$DOCUMENTS/")
            }
        }

        fun fields(path: String): JsonObject =
            Json.parseToJsonElement(send("GET", "$DOCUMENTS/$path").body()).jsonObject["fields"]?.jsonObject ?: JsonObject(emptyMap())

        private fun send(method: String, path: String, body: JsonElement? = null): HttpResponse<String> {
            val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it.toString()) } ?: HttpRequest.BodyPublishers.noBody()
            val request = HttpRequest.newBuilder(URI("http://$host/v1/$path")).method(method, publisher)
                .header("Content-Type", "application/json")
            token?.let { request.header("Authorization", "Bearer $it") }
            return http.send(request.build(), HttpResponse.BodyHandlers.ofString())
        }
    }

    private fun encode(write: Write): JsonObject = buildJsonObject {
        val name = "$DOCUMENTS/${write.path}"
        if (write.fields == null) {
            put("delete", name)
            return@buildJsonObject
        }
        val (times, values) = write.fields.entries.partition { it.value == ServerTime }
        putJsonObject("update") {
            put("name", name)
            put("fields", JsonObject(values.associate { it.key to encodeValue(it.value) }))
        }
        if (write.merge) putJsonObject("updateMask") { put("fieldPaths", JsonArray(values.map { JsonPrimitive(it.key) })) }
        put(
            "updateTransforms",
            JsonArray(
                times.map {
                    buildJsonObject {
                        put("fieldPath", it.key)
                        put("setToServerValue", "REQUEST_TIME")
                    }
                },
            ),
        )
    }

    private fun encodeValue(value: Any?): JsonObject = buildJsonObject {
        when (value) {
            null -> put("nullValue", JsonNull)
            is String -> put("stringValue", value)
            is Boolean -> put("booleanValue", value)
            is Int -> put("integerValue", value.toString())
            is Double -> put("doubleValue", value)
            is ByteArray -> put("bytesValue", Base64.getEncoder().encodeToString(value))
            is Instant -> put("timestampValue", value.toString())
            else -> error("Type non prévu : $value")
        }
    }

    /** L'émulateur accepte un jeton sans signature ; le vrai service, jamais. */
    fun unsignedToken(uid: String): String {
        val now = Instant.now().epochSecond
        val claims = buildJsonObject {
            put("iss", "https://securetoken.google.com/$PROJECT")
            put("aud", PROJECT)
            put("sub", uid)
            put("user_id", uid)
            put("iat", now)
            put("auth_time", now)
            put("exp", now + 3600)
            putJsonObject("firebase") { put("sign_in_provider", "anonymous") }
        }
        fun part(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.encodeToByteArray())
        return part("""{"alg":"none","typ":"JWT"}""") + "." + part(claims.toString()) + "."
    }

    companion object {
        /** Un projet « demo- » n'existe pas chez Google : rien ne peut en partir. */
        const val PROJECT = "demo-ajimi"
        const val DOCUMENTS = "projects/$PROJECT/databases/(default)/documents"
    }
}

fun JsonObject.value(name: String, type: String): String? = this[name]?.jsonObject?.get(type)?.jsonPrimitive?.content

fun JsonObject.text(name: String): String? = value(name, "stringValue")
