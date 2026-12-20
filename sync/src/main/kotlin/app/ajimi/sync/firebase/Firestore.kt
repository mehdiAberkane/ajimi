package app.ajimi.sync.firebase

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.util.Base64

/** Un document lu : son chemin sous la base, et ses champs dans la forme de l'API. */
internal class Document(val path: String, private val fields: JsonObject) {
    val id: String get() = path.substringAfterLast('/')

    fun text(name: String): String? = value(name, "stringValue")?.content
    fun int(name: String): Int? = value(name, "integerValue")?.content?.toIntOrNull()
    fun flag(name: String): Boolean? = value(name, "booleanValue")?.content?.toBooleanStrictOrNull()
    fun time(name: String): Instant? = value(name, "timestampValue")?.let { runCatching { Instant.parse(it.content) }.getOrNull() }
    fun bytes(name: String): ByteArray? =
        value(name, "bytesValue")?.let { runCatching { Base64.getDecoder().decode(it.content) }.getOrNull() }

    private fun value(name: String, type: String): JsonPrimitive? = runCatching {
        fields[name]?.jsonObject?.get(type)?.jsonPrimitive
    }.getOrNull()
}

internal sealed interface DocumentWrite {
    val path: String
}

/** Remplace le document par [fields] (texte, entier, booléen, octets, heure ou `null`), plus l'heure du serveur dans [serverTime]. */
internal class SetDocument(override val path: String, val fields: Map<String, Any?>, val serverTime: String? = null) : DocumentWrite

/** Change seulement [fields] et [serverTime] d'un document qui existe ; le reste ne bouge pas. */
internal class UpdateDocument(override val path: String, val fields: Map<String, Any?>, val serverTime: String? = null) : DocumentWrite

internal class DeleteDocument(override val path: String) : DocumentWrite

/** Les règles ont refusé l'écriture entière. [serverNow] : l'heure du serveur, s'il l'a donnée. */
internal class WriteRefused(val serverNow: Long?)

/**
 * Le peu de l'API web de Firestore dont la synchro a besoin, sans bibliothèque Google : rien de plus n'entre dans
 * l'APK, et aucune mesure d'usage.
 */
internal class Firestore(
    config: FirebaseConfig,
    private val account: TokenSource,
    private val http: FirebaseHttp,
    endpoint: String = "https://firestore.googleapis.com",
) {
    private val root = "projects/${config.projectId}/databases/(default)/documents"
    private val base = "$endpoint/v1/$root"

    /** Toutes les écritures passent, ou aucune. @return `null` si elles sont passées. */
    suspend fun commit(writes: List<DocumentWrite>): WriteRefused? {
        val reply = send("$base:commit", buildJsonObject { put("writes", JsonArray(writes.map(::encode))) })
        if (reply.status == 403) return WriteRefused(reply.date)
        check(reply)
        return null
    }

    /** Les documents qui existent parmi [paths]. [fields] : les seuls champs à rapporter. */
    suspend fun get(paths: List<String>, fields: List<String>): List<Document> {
        if (paths.isEmpty()) return emptyList()
        val body = buildJsonObject {
            putJsonArray("documents") { paths.forEach { add("$root/$it") } }
            putJsonObject("mask") { putJsonArray("fieldPaths") { fields.forEach { add(it) } } }
        }
        return read("$base:batchGet", body).mapNotNull { (it["found"] as? JsonObject)?.let(::document) }
    }

    /**
     * Les documents de [parent]/[collection] dont l'heure [field] dépasse [after], du plus ancien au plus récent.
     *
     * @return l'heure (du serveur) à laquelle la première page a été lue : tout ce qui était alors écrit a été rendu.
     */
    suspend fun changes(
        parent: String,
        collection: String,
        field: String,
        after: Instant?,
        pageSize: Int,
        onEach: (Document) -> Unit,
    ): Instant = changes(parent, collection, field, after, pageSize, max = Int.MAX_VALUE, resume = null, onEach).readAt

    /**
     * Comme l'autre [changes], mais s'arrête à la fin de la page où [max] documents ont été rendus (AJI-48), et peut
     * reprendre juste après [resume] (le dernier document d'un appel précédent) au lieu de partir de [after].
     */
    suspend fun changes(
        parent: String,
        collection: String,
        field: String,
        after: Instant?,
        pageSize: Int,
        max: Int,
        resume: Resume?,
        onEach: (Document) -> Unit,
    ): Changes {
        var readAt: Instant? = null
        var last = resume
        var count = 0
        var full: Boolean
        do {
            val rows = read("$base/$parent:runQuery", query(collection, field, after, pageSize, last))
            readAt = readAt ?: rows.firstNotNullOfOrNull { row -> (row["readTime"] as? JsonPrimitive)?.let { Instant.parse(it.content) } }
            val page = rows.mapNotNull { (it["document"] as? JsonObject)?.let(::document) }
            page.forEach(onEach)
            count += page.size
            page.lastOrNull()?.let { document -> last = document.time(field)?.let { Resume(it, document.path) } ?: last }
            full = page.size == pageSize
        } while (full && count < max)
        return Changes(readAt ?: throw FirebaseUnavailableException("réponse incomplète"), more = full, last = last)
    }

    /** Un document dans l'ordre de [changes] : son heure, puis son chemin. */
    data class Resume(val time: Instant, val path: String)

    /** @param more vrai si la lecture a été coupée à [max] : la suite reprend après [last]. */
    data class Changes(val readAt: Instant, val more: Boolean, val last: Resume?)

    /** Les [count] plus anciens documents de [parent]/[collection], selon l'heure [field]. */
    suspend fun first(parent: String, collection: String, field: String, count: Int): List<Document> =
        read("$base/$parent:runQuery", query(collection, field, after = null, count, last = null))
            .mapNotNull { (it["document"] as? JsonObject)?.let(::document) }

    /** Jusqu'à [count] documents de [parent]/[collection] dont l'heure [field] est avant [before], sans leur contenu. */
    suspend fun oldest(parent: String, collection: String, field: String, before: Instant, count: Int): List<Document> {
        val body = buildJsonObject {
            putJsonObject("structuredQuery") {
                putJsonObject("select") { putJsonArray("fields") { addJsonObject { put("fieldPath", field) } } }
                putJsonArray("from") { addJsonObject { put("collectionId", collection) } }
                putJsonObject("where") {
                    putJsonObject("fieldFilter") {
                        putJsonObject("field") { put("fieldPath", field) }
                        put("op", "LESS_THAN")
                        putJsonObject("value") { put("timestampValue", before.toString()) }
                    }
                }
                putJsonArray("orderBy") {
                    addJsonObject {
                        putJsonObject("field") { put("fieldPath", field) }
                        put("direction", "ASCENDING")
                    }
                }
                put("limit", count)
            }
        }
        return read("$base/$parent:runQuery", body).mapNotNull { (it["document"] as? JsonObject)?.let(::document) }
    }

    /** Les [count] premiers documents de [parent]/[collection] par leur nom, avec seulement [fields] : sans index à entretenir. */
    suspend fun some(parent: String, collection: String, fields: List<String>, count: Int): List<Document> {
        val body = buildJsonObject {
            putJsonObject("structuredQuery") {
                putJsonObject("select") {
                    putJsonArray("fields") { (fields + "__name__").forEach { addJsonObject { put("fieldPath", it) } } }
                }
                putJsonArray("from") { addJsonObject { put("collectionId", collection) } }
                put("limit", count)
            }
        }
        return read("$base/$parent:runQuery", body).mapNotNull { (it["document"] as? JsonObject)?.let(::document) }
    }

    private fun query(collection: String, field: String, after: Instant?, limit: Int, last: Resume?) = buildJsonObject {
        putJsonObject("structuredQuery") {
            putJsonArray("from") { addJsonObject { put("collectionId", collection) } }
            if (after != null) {
                putJsonObject("where") {
                    putJsonObject("fieldFilter") {
                        putJsonObject("field") { put("fieldPath", field) }
                        put("op", "GREATER_THAN")
                        putJsonObject("value") { put("timestampValue", after.toString()) }
                    }
                }
            }
            putJsonArray("orderBy") {
                listOf(field, "__name__").forEach { name ->
                    addJsonObject {
                        putJsonObject("field") { put("fieldPath", name) }
                        put("direction", "ASCENDING")
                    }
                }
            }
            if (last != null) {
                putJsonObject("startAt") {
                    putJsonArray("values") {
                        addJsonObject { put("timestampValue", last.time.toString()) }
                        addJsonObject { put("referenceValue", "$root/${last.path}") }
                    }
                    put("before", false)
                }
            }
            put("limit", limit)
        }
    }

    private suspend fun read(url: String, body: JsonObject): List<JsonObject> {
        val reply = send(url, body)
        if (reply.status == 403) throw AccessRefusedException()
        check(reply)
        return try {
            Json.parseToJsonElement(reply.body).jsonArray.map { it.jsonObject }
        } catch (_: IllegalArgumentException) {
            throw FirebaseUnavailableException("réponse illisible")
        }
    }

    private suspend fun send(url: String, body: JsonElement): HttpReply {
        val text = body.toString()
        val token = account.token()
        val reply = http.post(url, "application/json", token, text)
        // Jeton périmé plus tôt que prévu (téléphone en veille) : un nouveau, une seule fois.
        return if (reply.status == 401) http.post(url, "application/json", account.token(rejected = token), text) else reply
    }

    private fun check(reply: HttpReply) {
        when (reply.status) {
            200 -> Unit
            429 -> throw QuotaReachedException()
            else -> throw FirebaseUnavailableException("réponse ${reply.status}")
        }
    }

    private fun document(json: JsonObject): Document? {
        val name = (json["name"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("$root/") } ?: return null
        return Document(name.removePrefix("$root/"), json["fields"] as? JsonObject ?: JsonObject(emptyMap()))
    }

    private fun encode(write: DocumentWrite): JsonObject = buildJsonObject {
        when (write) {
            is DeleteDocument -> put("delete", "$root/${write.path}")
            is SetDocument -> putFields(write.path, write.fields, write.serverTime)
            is UpdateDocument -> {
                putFields(write.path, write.fields, write.serverTime)
                putJsonObject("updateMask") { putJsonArray("fieldPaths") { write.fields.keys.forEach { add(it) } } }
                putJsonObject("currentDocument") { put("exists", true) }
            }
        }
    }

    private fun JsonObjectBuilder.putFields(path: String, fields: Map<String, Any?>, serverTime: String?) {
        putJsonObject("update") {
            put("name", "$root/$path")
            put("fields", JsonObject(fields.mapValues { encodeValue(it.value) }))
        }
        if (serverTime == null) return
        putJsonArray("updateTransforms") {
            addJsonObject {
                put("fieldPath", serverTime)
                put("setToServerValue", "REQUEST_TIME")
            }
        }
    }

    private fun encodeValue(value: Any?): JsonObject = buildJsonObject {
        when (value) {
            null -> put("nullValue", JsonNull)
            is String -> put("stringValue", value)
            is Int -> put("integerValue", value.toString())
            is Boolean -> put("booleanValue", value)
            is Instant -> put("timestampValue", value.toString())
            is ByteArray -> put("bytesValue", Base64.getEncoder().encodeToString(value))
            else -> error("Type non prévu")
        }
    }
}
