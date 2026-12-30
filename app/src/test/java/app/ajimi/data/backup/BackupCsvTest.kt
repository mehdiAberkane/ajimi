package app.ajimi.data.backup

import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.PersonEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.local.VisitOpinionEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class BackupCsvTest {

    private val day = LocalDate.of(2026, 12, 1).toEpochDay()
    private val csv = BackupCsv(
        members = listOf(MemberEntity("a", "Alex"), MemberEntity("b", "Sam")),
        restaurants = listOf(
            RestaurantEntity(
                "r1",
                name = "Chez Lu",
                cuisine = "Thaï",
                priceLevel = 2,
                tags = listOf("terrasse", "calme"),
                placeStatus = "closed",
                phone = "01 99 00 00 00",
                closures = listOf("2027-08-01/2027-08-15"),
                diets = listOf("gluten_free", "vegan"),
            ),
        ),
        visits = listOf(
            VisitEntity(
                "v1",
                restaurantId = "r1",
                dateEpochDay = day,
                pricePaidCents = 2350,
                comment = "=1+1",
                partySize = 3,
                invitedBy = "person:zoe",
                currency = "JPY",
                localPriceCents = 3760_00,
                perEuro = 160.0,
            ),
            VisitEntity("v2", restaurantId = "r1", dateEpochDay = 0),
            VisitEntity("v4", restaurantId = "r1", visitYear = 2022),
            VisitEntity("v3", restaurantId = "supprimé"),
        ),
        dishes = listOf(DishEntity("d1", visitId = "v1", name = "Pad thaï")),
        ratings = listOf(
            RatingEntity("visit:v1:a", RatingEntity.TARGET_VISIT, "v1", "a", 8),
            RatingEntity("dish:d1:b", RatingEntity.TARGET_DISH, "d1", "b", 9),
            RatingEntity("visit-calm:v1:b", "visit-calm", "v1", "b", 6),
            RatingEntity("visit-food:v1:b", "visit-food", "v1", "b", 8),
        ),
        opinions = listOf(VisitOpinionEntity("opinion:v1:b", "v1", "b", "Très bon")),
        persons = listOf(PersonEntity("person:zoe", "Zoé")),
    )

    private fun lines(text: String) = text.removePrefix("\uFEFF").trimEnd().split("\r\n")

    @Test
    fun `restaurants are one row each`() {
        assertEquals(
            "Chez Lu;;;Thaï;€€;\"terrasse, calme\";;;;2027-08-01/2027-08-15;;;;Fermé définitivement;01 99 00 00 00;;\"Sans gluten, Végan\";r1",
            lines(csv.restaurants())[1],
        )
    }

    @Test
    fun `visits carry each member's note, and formulas are neutralised`() {
        val rows = lines(csv.visits())
        assertEquals(
            "Restaurant;Date;Prix payé (€);Personnes;Invité par;Note Alex;Note Sam;Critères Alex;Critères Sam;" +
                "Avis Alex;Avis Sam;Commentaire;Quartier;Identifiant du resto;Prix sur place;Devise",
            rows[0],
        )
        assertEquals("Chez Lu;2026-12-01;\"23,50\";3;Zoé;8;;;\"Cuisine 8, Calme 6\";;Très bon;'=1+1;;r1;\"3760,00\";JPY", rows[1])
        assertEquals("Chez Lu;;;;;;;;;;;;;r1;;", rows[2])
        assertEquals("Chez Lu;2022;;;;;;;;;;;;r1;;", rows[3])
        assertEquals(4, rows.size)
    }

    /** AJI-142 */
    @Test
    fun `former members keep their notes, and same names are told apart`() {
        val csv = BackupCsv(
            members = listOf(
                MemberEntity("a", "Julie"),
                MemberEntity("b", "Julie", deletedAt = 5),
                MemberEntity("c", "Parti sans rien", deletedAt = 5),
            ),
            restaurants = listOf(
                RestaurantEntity("r1", name = "Big Fernand", district = "Nantes", latitude = 47.2184, longitude = -1.5536),
                RestaurantEntity("r2", name = "Big Fernand", district = "Lille"),
            ),
            visits = listOf(VisitEntity("v1", restaurantId = "r1"), VisitEntity("v2", restaurantId = "r2")),
            dishes = emptyList(),
            ratings = listOf(RatingEntity("visit:v2:b", RatingEntity.TARGET_VISIT, "v2", "b", 7)),
        )
        val rows = lines(csv.visits())
        assertEquals(
            "Restaurant;Date;Prix payé (€);Personnes;Invité par;Note Julie (1);Note Julie (2)",
            rows[0].substringBefore(";Critères"),
        )
        assertEquals("Big Fernand;;;;;;;;;;;;Nantes;r1;;", rows[1])
        assertEquals("Big Fernand;;;;;;7;;;;;;Lille;r2;;", rows[2])
        assertEquals("47.2184;-1.5536", lines(csv.restaurants())[1].split(';').slice(11..12).joinToString(";"))
    }

    @Test
    fun `dishes name their restaurant and date`() {
        assertEquals("Chez Lu;2026-12-01;Pad thaï;;9;;;r1", lines(csv.dishes())[1])
    }
}
