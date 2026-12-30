package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RestaurantMergesTest {
    private val maps = "https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x47e66e2964e34e2d:0xb"
    private val blank = RestaurantFields("Vide", "", "", "", null, emptyList(), "", "")
    private val full = RestaurantFields(
        "Plein", "1 rue Inventée", "Paris 11e", "Japonais", 2, listOf("Ramen"), "Camille", "Très bon", maps,
        48.86, 2.35, "Mo-Fr 12:00-14:00", PlaceStatus.OPEN, "01 02 03 04 05", "https://exemple.test/table",
        listOf("2027-08-01/2027-08-15"), listOf("vegan"),
    )

    @Test
    fun `the kept card is completed, never overwritten`() {
        val filled = RestaurantMerges.merge(blank, "", full, "P1")
        assertEquals(full.copy(name = "Vide"), filled.fields)
        assertEquals("P1", filled.placeId)
        val other = full.copy(name = "Autre", address = "Ailleurs", priceLevel = 4, tags = listOf("ramen", "Terrasse"))
            .copy(closures = listOf("2027-12-24/2027-12-26"), diets = listOf("halal", "vegan"))
        val merged = RestaurantMerges.merge(full, "P1", other, "P2")
        assertEquals(
            full.copy(tags = listOf("Ramen", "Terrasse"), closures = full.closures + other.closures, diets = listOf("halal", "vegan")),
            merged.fields,
        )
        assertEquals("P1", merged.placeId)
        assertFalse(merged.noteCut)
        assertEquals(PlaceStatus.CLOSED, RestaurantMerges.merge(full, "", blank.copy(status = PlaceStatus.CLOSED), "").fields.status)
    }

    @Test
    fun `both notes are kept, and a note too long is announced`() {
        val merged = RestaurantMerges.merge(full, "", blank.copy(note = "Réserver"), "")
        assertEquals("Très bon\n\nRéserver", merged.fields.note)
        val long = RestaurantMerges.merge(full.copy(note = "a".repeat(1500)), "", blank.copy(note = "b".repeat(1500)), "")
        assertEquals(RestaurantForm.NOTE_MAX, long.fields.note.length)
        assertTrue(long.noteCut)
    }

    @Test
    fun `a Maps link wins, and the other link goes to the note`() {
        val post = blank.copy(sourceUrl = "https://exemple.test/article")
        val merged = RestaurantMerges.merge(post, "P-vieux", full.copy(note = ""), "P1")
        assertEquals(maps, merged.fields.sourceUrl)
        assertEquals("https://exemple.test/article", merged.fields.note)
        assertEquals("P1", merged.placeId)
        assertEquals("https://exemple.test/article", RestaurantMerges.merge(full.copy(note = ""), "", post, "").fields.note)
    }

    @Test
    fun `a position is never made of two halves`() {
        val merged = RestaurantMerges.merge(blank.copy(latitude = 1.0), "", full, "").fields
        assertEquals(48.86 to 2.35, merged.latitude to merged.longitude)
    }

    @Test
    fun `merges are followed to the end`() {
        val (targets, restore) = RestaurantMerges.resolve(mapOf("a" to "b", "b" to "c", "x" to "y"))
        assertEquals(mapOf("a" to "c", "b" to "c", "x" to "y"), targets)
        assertEquals(emptySet(), restore)
    }

    @Test
    fun `two opposite merges keep one card, the same on every phone`() {
        val (targets, restore) = RestaurantMerges.resolve(mapOf("b" to "a", "a" to "b", "c" to "b"))
        assertEquals(mapOf("b" to "a", "c" to "a"), targets)
        assertEquals(setOf("a"), restore)
    }
}
