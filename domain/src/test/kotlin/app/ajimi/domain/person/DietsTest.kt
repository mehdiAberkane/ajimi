package app.ajimi.domain.person

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DietsTest {
    @Test
    fun `a place suits only when every need is marked`() {
        assertTrue(Diets.suits(emptyList(), emptyList()))
        assertFalse(Diets.suits(listOf("vegetarian"), emptyList()), "sans marque, on ne sait pas")
        assertTrue(Diets.suits(listOf("vegetarian"), listOf("vegetarian")))
        assertTrue(Diets.suits(listOf("vegetarian"), listOf("vegan")))
        assertFalse(Diets.suits(listOf("vegan"), listOf("vegetarian")))
        assertFalse(Diets.suits(listOf("vegetarian", "gluten_free"), listOf("vegetarian")))
        assertFalse(Diets.suits(listOf("low_salt"), listOf("vegetarian")), "un régime d'une version plus récente compte aussi")
    }

    @Test
    fun `a list is bounded, sorted, and keeps the codes of a newer version`() {
        assertEquals(listOf("low_salt", "vegan"), Diets.toggle(listOf("low_salt"), Diet.VEGAN))
        assertEquals(listOf("low_salt"), Diets.toggle(listOf("vegan", "low_salt"), Diet.VEGAN))
        assertEquals(listOf("halal"), Diets.clean(listOf("halal", "halal", "Halal !", "", "x".repeat(31))))
        assertEquals(Diets.MAX_COUNT, Diets.clean(('a'..'z').map(Char::toString)).size)
        assertTrue(Diet.entries.all { it.wire.length <= Diets.CODE_MAX && Diets.codePattern.matches(it.wire) })
        assertEquals(listOf(Diet.VEGAN), Diets.known(listOf("low_salt", "vegan")))
    }

    @Test
    fun `the spreadsheet reads back what it writes`() {
        val all = Diets.clean(Diet.entries.map { it.wire })
        assertEquals(all, Diets.parse(Diets.format(all)))
        assertEquals(listOf("gluten_free", "vegetarian"), Diets.parse("vegetarien, SANS GLUTEN, autre chose"))
        assertEquals(emptyList(), Diets.parse(""))
    }
}
