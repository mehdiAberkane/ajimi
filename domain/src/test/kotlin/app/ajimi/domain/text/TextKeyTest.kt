package app.ajimi.domain.text

import app.ajimi.domain.dish.DishWishes
import app.ajimi.domain.lists.ThemeLists
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class TextKeyTest {
    private fun same(a: String, b: String) = assertEquals(TextKey.of(a), TextKey.of(b), "$a / $b")
    private fun different(a: String, b: String) = assertNotEquals(TextKey.of(a), TextKey.of(b), "$a / $b")

    @Test
    fun `case, spaces and accents do not count`() {
        same("Épicure", "epicure")
        same("Zoé  Martin", " zoe martin")
        same("Gyōza", "gyoza")
        same("Phở", "pho")
        same("Ταβέρνα", "ταβερνα")
        same("Йогурт", "иогурт")
        assertEquals("epicure", TextKey.of("Épicure"))
    }

    /** AJI-141 */
    @Test
    fun `a sign that makes another letter counts`() {
        different("かき", "がき")
        different("ハン", "パン")
        different("バン", "パン")
        // « Riz » et « entrer ».
        different("ข้าว", "เข้า")
        different("กิน", "กัน")
        different("की", "कि")
        assertNotEquals(ThemeLists.idFor("かき"), ThemeLists.idFor("がき"))
        assertNotEquals(DishWishes.idFor("r1", "ハン"), DishWishes.idFor("r1", "パン"))
    }

    @Test
    fun `the way a text was typed does not count`() {
        for (text in listOf("がき", "Épicure", "빙수", "ข้าว")) {
            same(text, Normalizer.normalize(text, Normalizer.Form.NFD))
            same(text, Normalizer.normalize(text, Normalizer.Form.NFC))
        }
        same("❤️ Ramen", "❤ ramen")
        same("مَطْعَم", "مطعم")
    }

    @Test
    fun `identifiers already written do not change`() {
        // Les clés d'avant AJI-141 : tous les signes combinants en moins, sans recomposer.
        for (name in listOf("Épicure", "Crêperie de l'Œuvre", "빙수", "東京 2027", "Тёплый", "Ñandú")) {
            val before = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
            assertEquals(before, TextKey.of(name))
        }
    }
}
