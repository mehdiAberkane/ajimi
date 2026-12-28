package app.ajimi.ui

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.ajimi.R
import app.ajimi.ui.components.AppLanguage
import app.ajimi.ui.components.Shown
import app.ajimi.ui.restaurant.formatDay
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Une seule langue à la fois : textes, dates et nombres (AJI-137). */
@RunWith(RobolectricTestRunner::class)
class TranslationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val day = LocalDate.of(2026, 12, 28).toEpochDay()

    private fun use24Hours(value: String) = Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, value)

    @Test
    @Config(qualifiers = "en-rUS")
    fun `an English phone gets English texts, dates and numbers`() {
        assertEquals("en", context.getString(R.string.app_language))
        assertEquals("en", AppLanguage.tag)
        assertEquals("Dec 28, 2026", formatDay(day))
        assertEquals(listOf("7.5", "38.50 €", "1.2 km"), listOf(Shown.score(7.5), Shown.money(3850), Shown.distance(1.2, false)))
        use24Hours("12")
        assertEquals("8:05 PM", Shown.time(context, LocalTime.of(20, 5)).replace('\u202f', ' '))
        use24Hours("24")
        assertEquals("20:05", Shown.time(context, LocalTime.of(20, 5)))
    }

    @Test
    fun `a French phone stays French, whatever its clock`() {
        assertEquals("fr", context.getString(R.string.app_language))
        assertEquals("28 déc. 2026", formatDay(day))
        assertEquals(listOf("7,5", "38,50 €"), listOf(Shown.score(7.5), Shown.money(3850)))
        use24Hours("24")
        assertEquals("20:05", Shown.time(context, LocalTime.of(20, 5)))
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `a phone in another language gets French only`() {
        assertEquals("fr", context.getString(R.string.app_language))
        assertEquals("fr", AppLanguage.tag)
        assertEquals("28 déc. 2026", formatDay(day))
    }

    /** Nom → valeurs (une, ou une par quantité). */
    private fun texts(folder: String): Map<String, Map<String, String>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        val children = (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }
        return children.associate { text ->
            val items = text.getElementsByTagName("item")
            text.getAttribute("name") to if (items.length == 0) {
                mapOf("" to text.textContent)
            } else {
                (0 until items.length).map { items.item(it) as Element }.associate { it.getAttribute("quantity") to it.textContent }
            }
        }
    }

    @Test
    fun `every text has its translation, with the same values in it`() {
        val french = texts("values")
        val english = texts("values-en")
        assertEquals(french.keys, english.keys)
        val value = Regex("%(\\d\\$)?[\\d.]*[dsf]")
        for ((name, texts) in french) {
            val translated = english.getValue(name)
            val quantities = texts.keys - "many"
            assertEquals(quantities, translated.keys, name)
            for (q in quantities) {
                fun String.values() = value.findAll(this).map { it.value }.sorted().toList()
                assertEquals(texts.getValue(q).values(), translated.getValue(q).values(), "$name $q")
                assertTrue(translated.getValue(q).none { it in "«»éèêàçù" }, "$name : resté en français ?")
            }
        }
    }
}
