package app.ajimi.domain.lists

import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.Tonight
import app.ajimi.domain.tonight.TonightFilter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemeListsTest {
    @Test
    fun `a name is tidied, and refused when empty or too long`() {
        assertEquals("Tokyo 2027", ThemeLists.clean("  Tokyo   2027 "))
        assertNull(ThemeLists.clean("   "))
        assertNull(ThemeLists.clean("x".repeat(ThemeLists.MAX_LENGTH + 1)))
        assertEquals("x".repeat(ThemeLists.MAX_LENGTH), ThemeLists.clean("x".repeat(ThemeLists.MAX_LENGTH)))
    }

    @Test
    fun `two phones naming a list alike write the same list`() {
        assertEquals(ThemeLists.idFor("Anniversaires"), ThemeLists.idFor("anniversaires "))
        assertEquals(ThemeLists.idFor("Été"), ThemeLists.idFor("ete"))
        assertEquals("list:tokyo|r1", ThemeLists.itemIdFor(ThemeLists.idFor("Tokyo"), "r1"))
    }

    @Test
    fun `lists are sorted by name and found whatever the accents`() {
        val lists = listOf(ThemeList("b", "Été"), ThemeList("a", "anniversaires"), ThemeList("c", "Tokyo"))
        assertEquals(listOf("a", "b", "c"), ThemeLists.sorted(lists).map { it.id })
        assertEquals("b", ThemeLists.named(lists, "ete")?.id)
        assertNull(ThemeLists.named(lists, "Lyon"))
    }

    @Test
    fun `tonight keeps only the restaurants of a chosen list`() {
        val inTokyo = Candidate("r1", "Lu", "", "", null, 0, null, listIds = setOf("list:tokyo"))
        val elsewhere = Candidate("r2", "Ko", "", "", null, 0, null)
        assertTrue(Tonight.matches(elsewhere, TonightFilter()))
        assertTrue(Tonight.matches(inTokyo, TonightFilter(lists = setOf("list:tokyo", "list:lyon"))))
        assertFalse(Tonight.matches(elsewhere, TonightFilter(lists = setOf("list:tokyo"))))
    }
}
