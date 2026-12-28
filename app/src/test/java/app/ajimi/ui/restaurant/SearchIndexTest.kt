package app.ajimi.ui.restaurant

import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.SearchTextRow
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchIndexTest {
    @Test
    fun `restaurant fields, dishes and comments are all searched`() {
        val index = searchIndex(
            listOf(
                RestaurantEntity(
                    "r",
                    name = "nom",
                    cuisine = "cuisine",
                    district = "quartier",
                    address = "adresse",
                    tags = listOf("terrasse", "brunch"),
                    recommendedBy = "Zoé",
                    note = "libre",
                ),
                RestaurantEntity("empty", name = "rien"),
            ),
            listOf(
                SearchTextRow("r", "ramen", "salé", "", 1),
                SearchTextRow("r", "", "", "bruyant", 2),
                SearchTextRow("r", "", "", "", 2, opinion = "inoubliable"),
                SearchTextRow("gone", "ramen", "", "", 3),
            ),
        )
        listOf("nom", "cuisine", "quartier", "adresse", "brunch", "zoe", "libre", "ramen", "sale", "bruyant", "inoubliable").forEach {
            assertEquals(listOf("r"), index.find(it).map { hit -> hit.restaurantId }, it)
        }
    }
}
