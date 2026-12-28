package app.ajimi.domain.takeout

import app.ajimi.domain.restaurant.PlaceStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Les tableurs de restos (AJI-165). Lieux inventés. */
class RestaurantTableTest {
    private fun read(text: String) = assertNotNull(RestaurantTable.parseAny("Mes restos.csv", text))
    private fun fields(text: String) = read(text).places.map { assertNotNull(it.fields) }

    @Test
    fun `a friend's spreadsheet is read whatever its separator and the order of its columns`() {
        for (s in listOf(",", ";", "\t")) {
            val text = listOf("Ville", "RESTO", "Prix", "Remarques", "Tel", "Inconnu").joinToString(s) + "\r\n" +
                listOf("Lyon", "\"Chez Lu; et Zoé, \"\"le vrai\"\"\"", "$$", "Midi", "04 00 00 00 00", "x").joinToString(s) + "\r\n"
            val lu = fields(text).single()
            assertEquals("Chez Lu; et Zoé, \"le vrai\"", lu.name)
            assertEquals(listOf("Lyon", "Midi", "04 00 00 00 00"), listOf(lu.district, lu.note, lu.phone))
            assertEquals(2, lu.priceLevel)
        }
    }

    @Test
    fun `the guard against formulas is removed, and a decimal comma understood`() {
        val (a, b) = fields("Nom;Latitude;Longitude;État\n'=1+1;40.75;'-73.98;En travaux\n'Tis;48,85;2,35;\n")
        assertEquals("=1+1", a.name)
        assertEquals(40.75 to -73.98, a.latitude to a.longitude)
        assertEquals(PlaceStatus.WORKS, a.status)
        assertEquals("'Tis", b.name)
        assertEquals(48.85 to 2.35, b.latitude to b.longitude)
    }

    @Test
    fun `what a card cannot hold goes to its note, and a row without a name is skipped`() {
        val list = read("Nom;Téléphone;Lien;Prix;Latitude\nLu;demander Zoé;www.exemple.test;35 €;200\n;0400000000;;;\n")
        val lu = assertNotNull(list.places.single().fields)
        assertEquals("www.exemple.test\ndemander Zoé", lu.note)
        assertEquals(listOf("", ""), listOf(lu.phone, lu.sourceUrl))
        assertNull(lu.priceLevel)
        assertNull(lu.latitude)
        assertEquals(1, list.skipped)
    }

    @Test
    fun `two places of the same name are two rows, the same row twice is one`() {
        assertEquals(2, read("Nom;Adresse\nPizza;1 rue A\nPizza;2 rue B\nPIZZA;1 rue a\n").places.size)
    }

    @Test
    fun `a Google list stays one, even with only articles`() {
        val google = read("Titre,Note,URL,Tags,Commentaire\nUn article,,https://exemple.test/a,,\n")
        assertFalse(google.isTable)
        assertTrue(google.places.isEmpty())
        assertTrue(read("Titre,URL,Adresse\nLu,https://exemple.test,1 rue A\n").isTable)
    }

    @Test
    fun `the visits and dishes of a backup are not restaurants, nor is any other text`() {
        assertNull(RestaurantTable.parseAny("visites.csv", "Restaurant;Date;Prix payé (€);Note Alex;Commentaire\nLu;2026-12-01;;;\n"))
        assertNull(RestaurantTable.parseAny("plats.csv", "Restaurant;Date;Plat;Commentaire\nLu;2026-12-01;Ramen;\n"))
        assertNull(RestaurantTable.parseAny("x.csv", "bonjour\n"))
        assertNull(RestaurantTable.parseAny("x.csv", ""))
    }

    private fun plan(text: String, vararg existing: ExistingRestaurant) = TakeoutImportPlanner.plan(
        listOf(read(text).let { it to TakeoutImportPlanner.guess(it) }),
        NotebookPlaces(existing.toList()),
    )

    @Test
    fun `a spreadsheet goes to try by default, and knows a card by its address or its place`() {
        val plan = plan(
            "Nom;Adresse;Latitude;Longitude\nLu;1 rue A;;\nSans adresse;;;\nIci;;45.0;4.0\nLoin;;45.0;4.0\nDoute;3 rue C;;\n",
            ExistingRestaurant("1", "Lu", "", false, address = "1 RUE A"),
            ExistingRestaurant("2", "Sans adresse", "", false),
            ExistingRestaurant("3", "Ici", "", false, latitude = 45.0, longitude = 4.0),
            ExistingRestaurant("4", "Loin", "", false, latitude = 48.0, longitude = 2.0),
            ExistingRestaurant("5", "Doute", "", false),
        )
        assertEquals(listOf("Loin"), plan.toCreate.map { it.place.name })
        assertEquals(1, plan.newToTry)
        assertEquals(listOf("Doute"), plan.questions.map { it.place.name })
    }

    @Test
    fun `two places of a chain share their website`() {
        val chain = ExistingRestaurant("1", "Nouilles Nord", "https://exemple.test", false, address = "1 rue A")
        val plan = plan("Nom;Adresse;Lien\nNouilles Nord;1 rue A;https://exemple.test\nNouilles Sud;2 rue B;https://exemple.test\n", chain)
        assertEquals(listOf("Nouilles Sud"), plan.toCreate.map { it.place.name })
        assertEquals(1, plan.alreadyPresent)
    }
}
