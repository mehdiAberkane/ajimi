package app.ajimi.sync.firebase

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le compte anonyme et les réponses inattendues du serveur, sans réseau. */
class FirebaseAccountTest {
    private val config = FirebaseConfig("demo-ajimi", "cle-de-test-0123456789")
    private var now = 0L
    private var saved: String? = null
    private val asked = mutableListOf<String>()
    private val replies = ArrayDeque<HttpReply>()

    private val store = object : TextStore {
        override suspend fun load() = saved
        override suspend fun save(value: String) {
            saved = value
        }
    }
    private val http = FirebaseHttp { url, _, token, body ->
        asked += "${url.substringBefore('?').substringAfterLast('/')} $token $body"
        replies.removeFirst()
    }

    private fun account() = FirebaseAccount(config, store, http) { now * 1_000_000_000 }

    private fun reply(status: Int, body: String = "{}") = replies.addLast(HttpReply(status, body, null))

    private fun signedUp() = reply(200, """{"idToken":"jeton1","refreshToken":"r1","expiresIn":"3600","localId":"u1"}""")

    private fun refreshed(n: Int, uid: String = "u1") =
        reply(200, """{"id_token":"jeton$n","refresh_token":"r$n","expires_in":"3600","user_id":"$uid"}""")

    @Test
    fun `an account is created once, kept, and its token renewed before it ends`() = runTest {
        val account = account()
        signedUp()
        assertEquals("u1", account.create())
        assertEquals("u1", account.create())
        assertEquals("jeton1", account.token())
        assertEquals(1, asked.size)

        now = 3_400
        refreshed(2)
        assertEquals("jeton2", account.token())
        assertEquals("jeton2", account.token())
        assertEquals("token null grant_type=refresh_token&refresh_token=r1", asked.last())

        // Après un redémarrage, on repart de ce qui est gardé.
        refreshed(3)
        assertEquals("jeton3", account().token())
        assertEquals("token null grant_type=refresh_token&refresh_token=r2", asked.last())
        assertEquals("u1", account().uid())
    }

    @Test
    fun `a lost account is never replaced in silence`() = runTest {
        assertFailsWith<AccountLostException> { account().uid() }
        assertFailsWith<AccountLostException> { account().token() }
        signedUp()
        account().create()
        for (reason in listOf("USER_NOT_FOUND", "USER_DISABLED", "INVALID_REFRESH_TOKEN", "TOKEN_EXPIRED")) {
            reply(400, """{"error":{"code":400,"message":"$reason"}}""")
            assertFailsWith<AccountLostException> { account().token() }
        }
        refreshed(2, uid = "autre")
        assertFailsWith<AccountLostException> { account().token() }
        assertTrue("u1" in saved!!)
        // Le compte d'un autre projet ne sert pas ici.
        val other = FirebaseAccount(FirebaseConfig("autre-projet", "cle-de-test-0123456789"), store, http)
        assertFailsWith<AccountLostException> { other.uid() }
    }

    @Test
    fun `an account is only replaced when asked, and the old one kept if that fails`() = runTest {
        val account = account()
        assertFalse(account.exists())
        signedUp()
        account.create()
        assertTrue(account.exists())

        reply(503)
        assertFailsWith<FirebaseUnavailableException> { account.create(replace = true) }
        assertEquals("u1", account.uid())
        reply(200, """{"idToken":"jeton9","refreshToken":"r9","expiresIn":"3600","localId":"u2"}""")
        assertEquals("u2", account.create(replace = true))
        assertEquals("jeton9", account.token())
        assertEquals("u2", account().uid())
    }

    @Test
    fun `failures are told apart and say nothing secret`() = runTest {
        reply(400, """{"error":{"message":"QUOTA_EXCEEDED : Exceeded quota"}}""")
        assertFailsWith<QuotaReachedException> { account().create() }
        reply(429)
        assertFailsWith<QuotaReachedException> { account().create() }
        reply(400, """{"error":{"message":"ADMIN_ONLY_OPERATION"}}""")
        assertFailsWith<SetupRefusedException> { account().create() }
        reply(503)
        assertFailsWith<FirebaseUnavailableException> { account().create() }
        for (body in listOf("<html>", "{}", "[]")) {
            reply(200, body)
            val error = assertFailsWith<FirebaseUnavailableException> { account().create() }
            assertFalse(config.apiKey in error.message!!)
        }
        assertNull(saved)
    }

    private fun tokens() = object : TokenSource {
        override suspend fun uid() = "u1"
        override suspend fun token(rejected: String?) = if (rejected == null) "ancien" else "nouveau"
    }

    @Test
    fun `an expired token is renewed once, and errors keep their meaning`() = runTest {
        val firestore = Firestore(config, tokens(), http)
        reply(401)
        reply(200, "[]")
        assertEquals(emptyList(), firestore.get(listOf("a/b"), listOf("x")))
        assertEquals(listOf("ancien", "nouveau"), asked.map { it.split(' ')[1] })

        repeat(2) { reply(401) }
        assertFailsWith<FirebaseUnavailableException> { firestore.get(listOf("a/b"), listOf("x")) }
        reply(429)
        assertFailsWith<QuotaReachedException> { firestore.commit(listOf(DeleteDocument("a/b"))) }
        reply(503)
        assertFailsWith<FirebaseUnavailableException> { firestore.commit(listOf(DeleteDocument("a/b"))) }
        reply(200, "<html>")
        assertFailsWith<FirebaseUnavailableException> { firestore.get(listOf("a/b"), listOf("x")) }
        reply(200, "[]")
        assertFailsWith<FirebaseUnavailableException> { firestore.changes("a", "b", "t", null, 10) {} }
    }

    @Test
    fun `a project from an invitation is checked`() {
        for (project in listOf("", "ajimi/../autre", "Ajimi", "ajimi?x=1", "a".repeat(40))) {
            assertFailsWith<IllegalArgumentException> { FirebaseConfig(project, config.apiKey) }
        }
        assertFailsWith<IllegalArgumentException> { FirebaseConfig("demo-ajimi", "cle&autre=1") }
    }

    @Test
    fun `requests are HTTPS only, bounded, and say nothing of the phone`() = runTest {
        assertFailsWith<IllegalArgumentException> { UrlConnectionFirebaseHttp.post("http://127.0.0.1/", "text/plain", null, "") }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var agent: String? = null
        server.createContext("/") { exchange ->
            agent = exchange.requestHeaders.getFirst("User-Agent")
            val bytes = exchange.requestBody.readBytes()
            exchange.sendResponseHeaders(if (exchange.requestURI.path == "/non") 403 else 200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/gros") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            runCatching { exchange.responseBody.use { out -> repeat(33) { out.write(ByteArray(1024 * 1024)) } } }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}"
            val reply = UrlConnectionFirebaseHttp.send("$url/non", "text/plain", "jeton", "é")
            assertEquals(403 to "é", reply.status to reply.body)
            assertTrue(reply.date != null)
            assertEquals("Ajimi-Android", agent)
            assertFailsWith<java.io.IOException> { UrlConnectionFirebaseHttp.send("$url/gros", "text/plain", null, "") }
        } finally {
            server.stop(0)
        }
    }
}
