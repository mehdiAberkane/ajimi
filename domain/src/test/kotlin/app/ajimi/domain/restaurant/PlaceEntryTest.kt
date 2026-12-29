package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Le champ unique de « Depuis Google Maps » (AJI-171). */
class PlaceEntryTest {
    private val id = "ChIJinvente0001abcdefghijkl"

    @Test
    fun `a link is read like a share, with or without text around`() {
        val short = assertIs<PlaceEntry.Link>(PlaceEntry.read(" https://maps.app.goo.gl/AbCdEf123 "))
        assertEquals(SharedPlace(url = "https://maps.app.goo.gl/AbCdEf123"), short.place)
        val text = "Takara\n1 rue Inventée, Lyon\nhttps://maps.app.goo.gl/AbCdEf123"
        assertEquals(SharedLink.parse(text), assertIs<PlaceEntry.Link>(PlaceEntry.read(text)).place)
    }

    @Test
    fun `an identifier is recognised, even one that does not start like the others`() {
        assertEquals(PlaceEntry.Id(id), PlaceEntry.read("$id\n"))
        assertEquals(PlaceEntry.Id("EicxMyBydWUgSW52ZW50w6ll"), PlaceEntry.read("EicxMyBydWUgSW52ZW50w6ll"))
        assertEquals(PlaceEntry.Id("GhIJinvente01"), PlaceEntry.read("place_id:GhIJinvente01"))
    }

    @Test
    fun `anything else is a name to look for`() {
        for (name in listOf("Takara", "Chez  Lu\nLyon", "LesPetitsPlatsDeMarieEtJean", "restaurant-inconnu-2026-a-lyon")) {
            assertEquals(PlaceEntry.Search(name.replace(Regex("\\s+"), " ")), PlaceEntry.read(name))
        }
        assertEquals(PlaceEntry.Empty, PlaceEntry.read(" \n"))
        assertIs<PlaceEntry.Search>(PlaceEntry.read("javascript:alert(1)"))
    }
}
