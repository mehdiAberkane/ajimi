package app.ajimi.sync.http

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Les garde-fous communs à tous les appels réseau (AJI-153), contre un serveur de cette machine. */
class SafeHttpTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val root = "http://127.0.0.1:${server.address.port}"
    private val seen = mutableListOf<String>()
    private val http = SafeHttp.local

    @AfterTest
    fun stop() = server.stop(0)

    private fun on(path: String, answer: (HttpExchange) -> Unit) {
        server.createContext(path) { exchange ->
            seen += "${exchange.requestMethod} ${exchange.requestURI.path}"
            exchange.use(answer)
        }
    }

    private fun HttpExchange.reply(status: Int, text: String) {
        val bytes = text.encodeToByteArray()
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.write(bytes)
    }

    private fun HttpExchange.redirect(to: String, status: Int = 302) {
        responseHeaders.add("Location", to)
        sendResponseHeaders(status, -1)
    }

    private suspend fun download(path: String, maxBytes: Long = 100): String =
        ByteArrayOutputStream().also { http.download(root + path, emptyMap(), it, maxBytes) }.toByteArray().decodeToString()

    @Test
    fun `only HTTPS addresses are called`() = runTest {
        on("/") { it.reply(200, "non") }
        for (url in listOf(root, "file:///etc/hosts", "ftp://example.test/", "//example.test", "")) {
            assertFailsWith<IllegalArgumentException> { SafeHttp.https.send(url, emptyMap(), maxBytes = 10) }
            assertFailsWith<IllegalArgumentException> { SafeHttp.https.download(url, emptyMap(), ByteArrayOutputStream(), 10) }
        }
        assertEquals(emptyList(), seen)
    }

    @Test
    fun `a request says only what it was given, and an error comes back with its text`() = runTest {
        val headers = mutableMapOf<String, String>()
        on("/") { exchange ->
            exchange.requestHeaders.forEach { (name, values) -> headers[name.lowercase()] = values.joinToString() }
            exchange.reply(403, "reçu ${exchange.requestBody.readBytes().decodeToString()}")
        }
        val reply = http.send(root, mapOf("X-Cle" to "essai"), "é", maxBytes = 100)
        assertEquals(403 to "reçu é", reply.status to reply.body)
        assertEquals("Ajimi-Android", headers["user-agent"])
        assertEquals("essai", headers["x-cle"])
        assertNull(headers["cookie"])

        http.send(root, mapOf("User-Agent" to "Autre"), maxBytes = 100)
        assertEquals("Autre", headers["user-agent"])
        assertEquals(listOf("POST /", "GET /"), seen)
    }

    @Test
    fun `a redirection is not followed, so a key never goes to another address`() = runTest {
        on("/ici") { it.redirect("$root/ailleurs") }
        on("/ailleurs") { it.reply(200, "non") }
        assertEquals(302, http.send("$root/ici", mapOf("X-Cle" to "essai"), maxBytes = 100).status)
        assertEquals(listOf("GET /ici"), seen)
    }

    @Test
    fun `a download follows redirections, but not out of HTTPS, nor for ever`() = runTest {
        on("/fichier") { it.redirect("/stockage", 307) }
        on("/stockage") { it.reply(200, "contenu") }
        on("/fuite") { it.redirect("file:///etc/hosts") }
        on("/boucle") { it.redirect("/boucle") }
        assertEquals("contenu", download("/fichier"))
        assertFailsWith<IOException> { download("/fuite") }
        seen.clear()
        assertFailsWith<IOException> { download("/boucle") }
        assertEquals(SafeHttp.MAX_REDIRECTS + 1, seen.size)
    }

    @Test
    fun `an answer too big is refused, whether it says so or not`() = runTest {
        on("/annonce") { it.reply(200, "x".repeat(11)) }
        on("/surprise") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write(ByteArray(11))
        }
        on("/juste") { it.reply(200, "x".repeat(10)) }
        for (path in listOf("/annonce", "/surprise")) {
            assertFailsWith<IOException> { http.send(root + path, emptyMap(), maxBytes = 10) }
            assertFailsWith<IOException> { download(path, maxBytes = 10) }
        }
        assertEquals(10, http.send("$root/juste", emptyMap(), maxBytes = 10).body.length)
        assertEquals(10, download("/juste", maxBytes = 10).length)
    }

    @Test
    fun `a download that is not there, or a silent server, is an error`() = runTest {
        on("/absent") { it.reply(404, "non") }
        assertFailsWith<IOException> { download("/absent") }
        on("/muet") { Thread.sleep(1_000) }
        assertFailsWith<SocketTimeoutException> { http.send("$root/muet", emptyMap(), maxBytes = 10, readTimeoutMillis = 100) }
    }
}
