package app.ajimi.domain.person

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PersonNameTest {

    @Test
    fun `the same name gives the same id on both phones`() {
        assertEquals(PersonName.idFor("Zoé  Martin"), PersonName.idFor(" zoe martin"))
        assertEquals("person:zoe martin", PersonName.idFor("ZOÉ Martin"))
    }

    @Test
    fun `names are cleaned and bounded`() {
        assertEquals("Julie", PersonName.clean("  Julie "))
        assertNull(PersonName.clean(" "))
        assertNull(PersonName.clean("x".repeat(41)))
    }

    @Test
    fun `suggestions match the start of any word`() {
        val people = listOf("Paul", "Julie Paulin", "Pauline", "Zoé")
        assertEquals(listOf("Paul", "Pauline", "Julie Paulin"), PersonName.suggest(people, "pau", { it }))
        assertEquals(listOf("Zoé"), PersonName.suggest(people, "zo", { it }))
        assertEquals(emptyList(), PersonName.suggest(people, " ", { it }))
    }
}
