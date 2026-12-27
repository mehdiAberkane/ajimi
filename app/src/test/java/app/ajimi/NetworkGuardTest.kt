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
        val sources = listOf("src/main", "src/release", "../sync/src/main", "../domain/src/main").map(::File)
        sources.forEach { check(it.isDirectory) { "Dossier introuvable : ${it.absolutePath}" } }
        val openers = sources.flatMap { it.walkTopDown() }
            .filter {
                it.extension == "kt" &&
                    Regex("openConnection|openStream\\(|java\\.net\\.(Socket|http)|okhttp3").containsMatchIn(it.readText())
            }
            .map { it.name }
        assertEquals(listOf("SafeHttp.kt"), openers)
    }
}
