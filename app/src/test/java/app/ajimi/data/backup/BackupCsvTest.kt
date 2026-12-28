package app.ajimi.data.backup

import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.MemberEntity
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
            ),
        ),
        visits = listOf(
            VisitEntity("v1", restaurantId = "r1", dateEpochDay = day, pricePaidCents = 2350, comment = "=1+1"),
            VisitEntity("v2", restaurantId = "r1", dateEpochDay = 0),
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
    )

    private fun lines(text: String) = text.removePrefix("\uFEFF").trimEnd().split("\r\n")

    @Test
    fun `restaurants are one row each`() {
        assertEquals("Chez Lu;;;Thaï;€€;\"terrasse, calme\";;;;;;;Fermé définitivement;01 99 00 00 00;", lines(csv.restaurants())[1])
    }

    @Test
    fun `visits carry each member's note, and formulas are neutralised`() {
        val rows = lines(csv.visits())
        assertEquals("Restaurant;Date;Prix payé (€);Note Alex;Note Sam;Critères Alex;Critères Sam;Avis Alex;Avis Sam;Commentaire", rows[0])
        assertEquals("Chez Lu;2026-12-01;\"23,50\";8;;;\"Cuisine 8, Calme 6\";;Très bon;'=1+1", rows[1])
        assertEquals("Chez Lu;;;;;;;;;", rows[2])
        assertEquals(3, rows.size)
    }

    @Test
    fun `dishes name their restaurant and date`() {
        assertEquals("Chez Lu;2026-12-01;Pad thaï;;9;", lines(csv.dishes())[1])
    }
}
