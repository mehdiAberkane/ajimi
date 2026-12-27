package app.ajimi

import app.ajimi.data.geo.UrlConnectionHttpsGet
import app.ajimi.data.places.UrlConnectionPlacesHttp
import app.ajimi.sync.firebase.UrlConnectionFirebaseHttp
import app.ajimi.update.UrlConnectionUpdateHttp
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Tous les appels réseau passent par les mêmes garde-fous, `SafeHttp` (AJI-153). */
class NetworkGuardTest {
    @Test
    fun `no caller accepts an address without HTTPS`() = runTest {
        val url = "http://127.0.0.1:9/"
        assertFailsWith<IllegalArgumentException> { UrlConnectionHttpsGet.get(url, "essai", 10) }
        assertFailsWith<IllegalArgumentException> { UrlConnectionPlacesHttp.send(url, emptyMap(), null) }
        assertFailsWith<IllegalArgumentException> { UrlConnectionFirebaseHttp.post(url, "text/plain", null, "") }
        assertFailsWith<IllegalArgumentException> { UrlConnectionUpdateHttp().getText(url, 10) }
    }

    @Test
    fun `nothing else in the shipped code opens a connection`() {
        val opening = Regex("openConnection|openStream\\(|java\\.net\\.(Socket|http)|okhttp3")
        assertEquals(listOf("SafeHttp.kt"), shippedCode().filter { opening.containsMatchIn(it.readText()) }.map { it.name })
    }

    /** Une adresse nouvelle doit d'abord dire, dans « Ce qui sort du téléphone », ce qu'on lui envoie (AJI-154). */
    @Test
    fun `every address in the shipped code is listed in the security notes`() {
        val hosts = shippedCode().flatMap { it.readLines() }
            .filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }
            .flatMap { line -> Regex("\"https?://([a-z0-9.-]+)").findAll(line).map { it.groupValues[1] } }
            // Des liens montrés, partagés ou reconnus : Ajimi ne les appelle pas.
            .toSet() - "www.google.com"
        assertTrue(hosts.size >= 8, "Adresses trouvées : $hosts")
        val sent = File("../docs/SECURITY.md").readText().substringAfter("## Ce qui sort du téléphone").substringBefore("\n## ")
        assertEquals(emptyList(), hosts.filterNot { "`$it`" in sent }, "Adresses absentes de docs/SECURITY.md")
    }

    private fun shippedCode(): List<File> = listOf("src/main", "src/release", "../sync/src/main", "../domain/src/main")
        .map(::File)
        .onEach { check(it.isDirectory) { "Dossier introuvable : ${it.absolutePath}" } }
        .flatMap { it.walkTopDown() }
        .filter { it.extension == "kt" }
}
