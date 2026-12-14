package app.ajimi.server

import app.ajimi.domain.journal.UuidV7
import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.server.PullPage
import app.ajimi.sync.server.ServerApi
import app.ajimi.sync.server.WireEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerTest {
    private val dir: Path = Files.createTempDirectory("ajimi-server-test")
    private val db = Database(dir.resolve("test.db"))
    private val photos = PhotoStore(dir.resolve("photos"))

    private var clock = 1_800_000_000_000L
    private fun id() = UuidV7.generate(clock++)

    private val notebook = id()
    private val julie = Member(notebook, id())
    private val nico = Member(notebook, id())
    private val stranger = Member(id(), id())

    @AfterTest
    fun cleanup() {
        db.close()
        dir.toFile().deleteRecursively()
    }

    private fun entry(by: Member, body: String = "{}", notebookId: String = by.notebookId) =
        SyncEnvelope(id(), notebookId, by.memberId, "%015d-%05d-%s".format(clock++, 0, "phone"), 1, body)

    private fun server(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { ajimiServer(db, photos) }
        block()
    }

    private suspend fun HttpClient.push(token: String, envelopes: List<SyncEnvelope>): HttpResponse = post(ServerApi.JOURNAL) {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(Json.encodeToString(ListSerializer(WireEnvelope.serializer()), envelopes.map(WireEnvelope::of)))
    }

    private suspend fun HttpClient.pull(token: String, since: String? = null, limit: Int? = null): PullPage {
        val query = listOfNotNull(since?.let { "since=$it" }, limit?.let { "limit=$it" }).joinToString("&")
        val response = get(ServerApi.JOURNAL + if (query.isEmpty()) "" else "?$query") { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, response.status)
        return Json.decodeFromString(PullPage.serializer(), response.bodyAsText())
    }

    @Test
    fun `health needs no token, everything else does`() = server {
        assertEquals("ok", client.get(ServerApi.HEALTH).bodyAsText())
        assertEquals(HttpStatusCode.Unauthorized, client.get(ServerApi.JOURNAL).status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(ServerApi.JOURNAL) { bearerAuth("ajm_nope") }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.push("ajm_nope", listOf(entry(julie))).status)
    }

    @Test
    fun `members of a notebook share its journal, once per entry, page by page`() = server {
        val julieToken = db.createToken(julie)
        val nicoToken = db.createToken(nico)
        val first = List(3) { entry(julie) }
        assertEquals(HttpStatusCode.NoContent, client.push(julieToken, first).status)
        // Renvoyé (une synchro interrompue) : pas de doublon.
        assertEquals(HttpStatusCode.NoContent, client.push(julieToken, first).status)
        val second = entry(nico)
        client.push(nicoToken, listOf(second))

        val page1 = client.pull(nicoToken, limit = 2)
        assertEquals(first.take(2), page1.envelopes.map(WireEnvelope::toEnvelope))
        assertTrue(page1.more)
        val page2 = client.pull(nicoToken, since = page1.cursor, limit = 2)
        assertEquals(listOf(first[2], second), page2.envelopes.map(WireEnvelope::toEnvelope))
        assertFalse(page2.more)
        val page3 = client.pull(nicoToken, since = page2.cursor)
        assertEquals(emptyList(), page3.envelopes)
        assertEquals(page2.cursor, page3.cursor)
        assertEquals(4, client.pull(julieToken).envelopes.size)
    }

    @Test
    fun `a member writes only in their own name, in their own notebook`() = server {
        val julieToken = db.createToken(julie)
        val strangerToken = db.createToken(stranger)
        // Au nom de Nico : refusé, et rien du lot n'est gardé.
        assertEquals(HttpStatusCode.Forbidden, client.push(julieToken, listOf(entry(julie), entry(nico))).status)
        // Dans un autre carnet : refusé.
        assertEquals(
            HttpStatusCode.Forbidden,
            client.push(strangerToken, listOf(entry(stranger, notebookId = notebook).copy(authorId = stranger.memberId))).status,
        )
        assertEquals(emptyList(), client.pull(julieToken).envelopes)

        client.push(strangerToken, listOf(entry(stranger)))
        client.push(julieToken, listOf(entry(julie)))
        assertEquals(1, client.pull(julieToken).envelopes.size)
        assertEquals(1, client.pull(strangerToken).envelopes.size)
    }

    @Test
    fun `malformed batches are refused`() = server {
        val token = db.createToken(julie)
        val bad = client.post(ServerApi.JOURNAL) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("pas du json")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals(HttpStatusCode.Forbidden, client.push(token, listOf(entry(julie).copy(hlc = "hier"))).status)
        assertEquals(
            HttpStatusCode.Forbidden,
            client.push(token, listOf(entry(julie, body = "x".repeat(ServerApi.MAX_BODY_CHARS + 1)))).status,
        )
        assertEquals(HttpStatusCode.BadRequest, client.get("${ServerApi.JOURNAL}?since=-1") { bearerAuth(token) }.status)
    }

    @Test
    fun `photos are checked against their hash and kept per notebook`() = server {
        val token = db.createToken(julie)
        val strangerToken = db.createToken(stranger)
        val bytes = "une photo".encodeToByteArray()
        val sha = Sha256.of(bytes)
        assertEquals(
            HttpStatusCode.BadRequest,
            client.put("${ServerApi.PHOTOS}/$sha") {
                bearerAuth(token)
                setBody("autre".encodeToByteArray())
            }.status,
        )
        assertEquals(HttpStatusCode.NotFound, client.get("${ServerApi.PHOTOS}/$sha") { bearerAuth(token) }.status)
        assertEquals(
            HttpStatusCode.NoContent,
            client.put("${ServerApi.PHOTOS}/$sha") {
                bearerAuth(token)
                setBody(bytes)
            }.status,
        )
        assertContentEquals(bytes, client.get("${ServerApi.PHOTOS}/$sha") { bearerAuth(token) }.bodyAsBytes())
        assertEquals(HttpStatusCode.NotFound, client.get("${ServerApi.PHOTOS}/$sha") { bearerAuth(strangerToken) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("${ServerApi.PHOTOS}/..%2F..%2Ftest.db") { bearerAuth(token) }.status)
    }

    @Test
    fun `any member erases a photo of their notebook, and only theirs`() = server {
        val token = db.createToken(julie)
        val other = db.createToken(nico)
        val strangerToken = db.createToken(stranger)
        val bytes = "une photo".encodeToByteArray()
        val sha = Sha256.of(bytes)
        listOf(token, strangerToken).forEach { owner ->
            client.put("${ServerApi.PHOTOS}/$sha") {
                bearerAuth(owner)
                setBody(bytes)
            }
        }
        suspend fun list(by: String) = client.get(ServerApi.PHOTOS) { bearerAuth(by) }.bodyAsText()
        assertEquals("[\"$sha\"]", list(other))

        assertEquals(HttpStatusCode.Unauthorized, client.delete("${ServerApi.PHOTOS}/$sha").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(ServerApi.PHOTOS).status)
        assertEquals(HttpStatusCode.BadRequest, client.delete("${ServerApi.PHOTOS}/..%2F..%2Ftest.db") { bearerAuth(token) }.status)
        // Deux fois : sans effet la seconde.
        repeat(2) { assertEquals(HttpStatusCode.NoContent, client.delete("${ServerApi.PHOTOS}/$sha") { bearerAuth(other) }.status) }
        assertEquals("[]", list(token))
        assertEquals(HttpStatusCode.NotFound, client.get("${ServerApi.PHOTOS}/$sha") { bearerAuth(token) }.status)
        assertEquals("[\"$sha\"]", list(strangerToken), "le même fichier dans un autre carnet reste")
        assertTrue(Files.exists(dir.resolve("test.db")))
    }

    @Test
    fun `tokens are stored hashed and can be revoked`() = server {
        val token = db.createToken(julie)
        assertTrue(token.startsWith(Database.TOKEN_PREFIX))
        assertFalse(Files.readAllBytes(dir.resolve("test.db")).decodeToString().contains(token))
        assertEquals(HttpStatusCode.OK, client.get(ServerApi.JOURNAL) { bearerAuth(token) }.status)
        assertEquals(1, db.revoke(julie))
        assertEquals(HttpStatusCode.Unauthorized, client.get(ServerApi.JOURNAL) { bearerAuth(token) }.status)
    }
}
