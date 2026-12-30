package app.ajimi.domain.geo

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AJI-173. Restos et adresses inventés. */
class StreetNumberTest {
    private val resto = place("Takara", "Rue Inventée")

    private fun place(name: String, road: String, number: String = "", latitude: Double = 45.76) =
        Place(name, "$road, 69001 Lyon", "", latitude, 4.84, name, road = road, houseNumber = number)

    @Test
    fun `without a result, the search goes on without the number, then with the address alone`() {
        assertEquals(
            listOf("Takara 19 rue Inventée 69001 Lyon", "Takara rue Inventée 69001 Lyon", "19 rue Inventée 69001 Lyon"),
            StreetNumber.attempts(" Takara  19 rue Inventée 69001 Lyon"),
        )
        assertEquals(listOf("19 bis, avenue Fictive", "avenue Fictive"), StreetNumber.attempts("19 bis, avenue Fictive"))
        assertEquals("Le 404 rue Inventée", StreetNumber.attempts("Le 404 12B rue Inventée")[1], "le nom garde son nombre")
    }

    @Test
    fun `a text without a street number is searched once`() {
        listOf("Takara Lyon", "Takara 69001 Lyon", "Le 404 Lyon", "rue du 8 mai 1945 Lyon").forEach {
            assertEquals(listOf(it), StreetNumber.attempts(it))
        }
    }

    @Test
    fun `the number typed is proposed for its own street only`() {
        val query = "Takara 19 bis rue inventee 69001 Lyon"
        assertEquals(NumberProposal("19 bis", typed = true), StreetNumber.typed(query, resto))
        assertNull(StreetNumber.typed(query, place("Takara", "Rue Fictive")))
        assertNull(StreetNumber.typed("Takara 19 rue Inventées", resto), "un autre nom qui commence pareil")
        assertNull(StreetNumber.typed(query, place("Takara", "Rue Inventée", "21")), "le numéro est connu")
        assertNull(StreetNumber.typed("Takara Lyon", resto))
        assertNull(StreetNumber.typed(query, place("Takara", "")))
    }

    @Test
    fun `the number next door is proposed only in the same street and close by`() {
        assertEquals(NumberProposal("19", typed = false), StreetNumber.nearby(resto, place("", "rue inventée", "19", 45.7602)))
        assertNull(StreetNumber.nearby(resto, place("", "Rue Fictive", "19")))
        assertNull(StreetNumber.nearby(resto, place("", "Rue Inventée", "19", 45.761)), "plus de 100 m")
        assertNull(StreetNumber.nearby(resto, place("", "Rue Inventée")))
        assertNull(StreetNumber.nearby(place("Takara", "Rue Inventée", "3"), place("", "Rue Inventée", "19")))
    }

    @Test
    fun `the middle of a street says nothing of a restaurant`() {
        assertTrue(StreetNumber.isWorthAsking(resto))
        assertFalse(StreetNumber.isWorthAsking(place("Rue Inventée", "Rue Inventée")))
        assertFalse(StreetNumber.isWorthAsking(place("Takara", "Rue Inventée", "3")))
        assertEquals("19 Rue Inventée, 69001 Lyon", StreetNumber.add("19", resto.address))
    }
}
