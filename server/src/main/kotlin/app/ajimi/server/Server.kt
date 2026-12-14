package app.ajimi.server

import app.ajimi.sync.server.PullPage
import app.ajimi.sync.server.ServerApi
import app.ajimi.sync.server.WireEnvelope
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Une requête refusée, avec un message sans donnée du carnet. */
class ApiError(val status: HttpStatusCode, message: String) : Exception(message)

/**
 * Les routes du serveur (contrat : [ServerApi]). Aucune donnée du carnet n'est journalisée : ni corps,
 * ni identifiant, ni jeton.
 */
fun Application.ajimiServer(db: Database, photos: PhotoStore) {
    install(StatusPages) {
        exception<ApiError> { call, e -> call.respondText(e.message.orEmpty(), status = e.status) }
        exception<SerializationException> { call, _ -> call.respondText("Corps illisible", status = HttpStatusCode.BadRequest) }
        exception<IllegalArgumentException> { call, e -> call.respondText(e.message.orEmpty(), status = HttpStatusCode.BadRequest) }
    }
    routing {
        get(ServerApi.HEALTH) { call.respondText("ok") }

        post(ServerApi.JOURNAL) {
            val member = call.member(db)
            val bytes = call.body(ServerApi.MAX_BATCH_BYTES)
            val wire = JSON.decodeFromString(ListSerializer(WireEnvelope.serializer()), bytes.decodeToString())
            if (wire.size > ServerApi.MAX_ENVELOPES_PER_BATCH) throw ApiError(HttpStatusCode.PayloadTooLarge, "Trop d'entrées")
            val envelopes = wire.map(WireEnvelope::toEnvelope)
            // Tout ou rien : un lot avec une seule entrée refusée n'est pas gardé du tout.
            envelopes.firstNotNullOfOrNull { Ids.check(it, member) }?.let { throw ApiError(HttpStatusCode.Forbidden, it) }
            db.append(envelopes)
            call.respond(HttpStatusCode.NoContent)
        }

        get(ServerApi.JOURNAL) {
            val member = call.member(db)
            val since =
                call.request.queryParameters["since"]?.let {
                    it.toLongOrNull()?.takeIf { n -> n >= 0 }
                        ?: throw ApiError(HttpStatusCode.BadRequest, "Curseur invalide")
                }
                    ?: 0L
            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: ServerApi.DEFAULT_PAGE).coerceIn(1, ServerApi.MAX_PAGE)
            // Un de plus que demandé, pour savoir s'il en reste.
            val rows = db.page(member.notebookId, since, limit + 1)
            val page = rows.take(limit)
            val cursor = page.lastOrNull()?.first ?: since
            val body = JSON.encodeToString(
                PullPage.serializer(),
                PullPage(page.map { WireEnvelope.of(it.second) }, cursor.toString(), rows.size > limit),
            )
            call.respondText(body, ContentType.Application.Json)
        }

        put("${ServerApi.PHOTOS}/{sha256}") {
            val member = call.member(db)
            val sha256 = call.parameters["sha256"].orEmpty()
            photos.put(member.notebookId, sha256, call.body(ServerApi.MAX_PHOTO_BYTES))
            call.respond(HttpStatusCode.NoContent)
        }

        get("${ServerApi.PHOTOS}/{sha256}") {
            val member = call.member(db)
            val bytes = photos.get(member.notebookId, call.parameters["sha256"].orEmpty())
                ?: throw ApiError(HttpStatusCode.NotFound, "Photo absente")
            call.response.header(HttpHeaders.CacheControl, "private, max-age=31536000, immutable")
            call.respondBytes(bytes, ContentType("image", "webp"))
        }

        delete("${ServerApi.PHOTOS}/{sha256}") {
            val member = call.member(db)
            photos.delete(member.notebookId, call.parameters["sha256"].orEmpty())
            call.respond(HttpStatusCode.NoContent)
        }

        get(ServerApi.PHOTOS) {
            val member = call.member(db)
            val body = JSON.encodeToString(ListSerializer(String.serializer()), photos.list(member.notebookId))
            call.respondText(body, ContentType.Application.Json)
        }
    }
}

private val JSON = Json { ignoreUnknownKeys = true }

/** Le membre que désigne le jeton, ou 401. */
private fun ApplicationCall.member(db: Database): Member {
    val header = request.headers[HttpHeaders.Authorization].orEmpty()
    val token = header.removePrefix("Bearer ").takeIf { header.startsWith("Bearer ") }
    return token?.let(db::memberFor) ?: throw ApiError(HttpStatusCode.Unauthorized, "Jeton absent ou inconnu")
}

/** Le corps, s'il annonce sa taille et qu'elle ne dépasse pas [max] ; sinon 411 ou 413. */
private suspend fun ApplicationCall.body(max: Long): ByteArray {
    val length = request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        ?: throw ApiError(HttpStatusCode.LengthRequired, "Taille du corps requise")
    if (length > max) throw ApiError(HttpStatusCode.PayloadTooLarge, "Corps trop grand")
    val bytes = receive<ByteArray>()
    if (bytes.size.toLong() > max) throw ApiError(HttpStatusCode.PayloadTooLarge, "Corps trop grand")
    return bytes
}
