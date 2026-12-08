package app.ajimi.domain.takeout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Exemples inventés, au format constaté dans un export Google Takeout « Enregistré ». */
class GoogleSavedListsTest {

    private fun url(name: String, cidHex: String) =
        "https://www.google.com/maps/place/$name/data=!4m2!3m1!1s0x47e66e1f06e2b70f:0x$cidHex"

    @Test
    fun `a list with a description, a blank line and an empty row is read`() {
        val csv = "Nos adresses préférées\n\nTitre,Note,URL,Tags,Commentaire\n,,,,\n" +
            "Chez Lu,,${url("Chez+Lu", "1a")},,\n" +
            "\"Le Bistrot, du coin\",\"Très bon\n\"\"menu\"\" du midi\",${url("Le+Bistrot", "ff")},,\n"
        val list = GoogleSavedLists.parse("Takeout/Enregistré/Validé.csv", csv)!!

        assertEquals("Validé", list.name)
        assertEquals(0, list.skipped)
        assertEquals(listOf("Chez Lu", "Le Bistrot, du coin"), list.places.map { it.name })
        assertEquals("Très bon\n\"menu\" du midi", list.places[1].note)
        assertEquals(listOf("cid:26", "cid:255"), list.places.map { it.key })
    }

    @Test
    fun `English headers, CRLF and a byte order mark are accepted`() {
        val csv = "﻿Title,Note,URL,Tags,Comment\r\nChez Lu,,${url("Chez+Lu", "1a")},,\r\n"
        assertEquals(listOf("Chez Lu"), GoogleSavedLists.parse("Want to go.csv", csv)!!.places.map { it.name })
    }

    @Test
    fun `web articles and nameless rows are skipped`() {
        val csv = "Titre,Note,URL,Tags,Commentaire\n" +
            "Un article,,https://www.example.com/article,,\n" +
            ",,https://www.google.com/maps/place//data=!4m2!3m1!1s0x1:0x2,,\n" +
            ",,javascript:alert(1),,\n" +
            "Chez Lu,,${url("Chez+Lu", "1a")},,\n"
        val list = GoogleSavedLists.parse("À visiter.csv", csv)!!
        assertEquals(1, list.places.size)
        assertEquals(3, list.skipped)
    }

    @Test
    fun `the name comes from the link when the title is empty`() {
        val csv = "Titre,Note,URL,Tags,Commentaire\n,,${url("Caf%C3%A9+Zo%C3%A9", "1a")},,\n" +
            ",,https://www.google.com/maps/search/Pizza+Napoli,,\n"
        val list = GoogleSavedLists.parse("x.csv", csv)!!
        assertEquals(listOf("Café Zoé", "Pizza Napoli"), list.places.map { it.name })
        assertEquals("name:pizza napoli", list.places[1].key)
    }

    @Test
    fun `an empty list has no places`() {
        assertEquals(emptyList(), GoogleSavedLists.parse("Null.csv", "Titre,Note,URL,Tags,Commentaire\n")!!.places)
    }

    @Test
    fun `other files and oversized files are refused`() {
        assertNull(GoogleSavedLists.parse("a.csv", "Nom,Adresse\nx,y\n"))
        assertNull(GoogleSavedLists.parse("a.csv", ""))
        val tooMany = "Titre,Note,URL\n" + "Chez Lu,,${url("Chez+Lu", "1a")}\n".repeat(GoogleSavedLists.MAX_ROWS + 1)
        assertNull(GoogleSavedLists.parse("a.csv", tooMany))
    }

    @Test
    fun `the CID comes from the feature id or the cid parameter`() {
        assertEquals("10910371679087245935", GoogleSavedLists.cid(url("x", "97696d3c8b7a3a6f")))
        assertEquals("8311", GoogleSavedLists.cid("http://maps.google.com/?cid=8311"))
        assertNull(GoogleSavedLists.cid("https://maps.app.goo.gl/AbCdEf"))
    }

    @Test
    fun `only Google Maps links count`() {
        assertEquals(true, GoogleSavedLists.isGoogleMapsUrl("https://www.google.fr/maps/place/x"))
        assertEquals(true, GoogleSavedLists.isGoogleMapsUrl("http://maps.google.com/?cid=1"))
        assertEquals(false, GoogleSavedLists.isGoogleMapsUrl("https://www.google.com/search?q=x"))
        assertEquals(false, GoogleSavedLists.isGoogleMapsUrl("https://google.com.evil.example/maps/x"))
    }
}
