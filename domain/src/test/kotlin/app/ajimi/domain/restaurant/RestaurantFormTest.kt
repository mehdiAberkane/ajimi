package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RestaurantFormTest {

    @Test
    fun `the inputs to fix come from top to bottom, whatever the reason`() {
        fun inputs(draft: RestaurantDraft) = assertIs<RestaurantForm.Result.Invalid>(RestaurantForm.validate(draft)).inputs
        assertEquals(listOf(RestaurantInput.NAME), inputs(RestaurantDraft()))
        assertEquals(
            listOf(RestaurantInput.DISTRICT, RestaurantInput.PHONE, RestaurantInput.NOTE, RestaurantInput.LINK),
            inputs(
                RestaurantDraft(name = "A", note = "x".repeat(2001), sourceUrl = "ftp://x", phone = "abc", district = "x".repeat(61)),
            ),
        )
    }

    @Test
    fun `a draft is cleaned`() {
        val result = RestaurantForm.validate(
            RestaurantDraft(
                name = "  Chez\tLu ",
                cuisine = "Thaï",
                priceLevel = 2,
                tags = "ramen, Terrasse ,, RAMEN",
                note = " Prendre le curry.\r\nRéserver. ",
            ),
        )
        val fields = assertIs<RestaurantForm.Result.Valid>(result).fields
        assertEquals("Chez Lu", fields.name)
        assertEquals(listOf("ramen", "Terrasse"), fields.tags)
        assertEquals("Prendre le curry.\nRéserver.", fields.note)
        assertEquals(2, fields.priceLevel)
    }

    @Test
    fun `invalid drafts are refused`() {
        fun errors(draft: RestaurantDraft) = assertIs<RestaurantForm.Result.Invalid>(RestaurantForm.validate(draft)).errors
        assertEquals(setOf(RestaurantError.NAME_REQUIRED), errors(RestaurantDraft(name = "   ")))
        assertEquals(setOf(RestaurantError.TOO_LONG), errors(RestaurantDraft(name = "x".repeat(101))))
        assertEquals(setOf(RestaurantError.INVALID_PRICE), errors(RestaurantDraft(name = "A", priceLevel = 5)))
    }

    @Test
    fun `the link and position are kept when valid`() {
        fun valid(draft: RestaurantDraft) = assertIs<RestaurantForm.Result.Valid>(RestaurantForm.validate(draft)).fields
        val fields = valid(RestaurantDraft(name = "Lu", sourceUrl = " https://chezlu.fr ", latitude = 48.8, longitude = 2.3))
        assertEquals("https://chezlu.fr", fields.sourceUrl)
        assertEquals(48.8, fields.latitude)
        assertEquals(null, valid(RestaurantDraft(name = "Lu", latitude = 48.8)).latitude)
        val errors = assertIs<RestaurantForm.Result.Invalid>(
            RestaurantForm.validate(RestaurantDraft(name = "Lu", sourceUrl = "ftp://x")),
        ).errors
        assertEquals(setOf(RestaurantError.INVALID_LINK), errors)
    }

    @Test
    fun `tags are bounded`() {
        val many = (1..30).joinToString(",") { "tag$it" }
        assertEquals(Tags.MAX_COUNT, Tags.parse(many).size)
        assertEquals(Tags.MAX_LENGTH, Tags.parse("y".repeat(50)).single().length)
        assertEquals("a, b", Tags.format(listOf("a", "b")))
    }

    @Test
    fun `tried restaurants are ranked by average`() {
        val items = listOf("B" to 7.0, "a" to null, "C" to 9.5, "A" to 7.0)
        assertEquals(listOf("C", "A", "B", "a"), Ranking.byAverage(items, { it.second }, { it.first }).map { it.first })
        assertEquals("7,5", Ranking.format(7.46))
        assertEquals("8", Ranking.format(8.0))
    }

    @Test
    fun `readable hours are written as OSM, others are kept as typed`() {
        fun hours(text: String) =
            (RestaurantForm.validate(RestaurantDraft(name = "A", openingHours = text)) as RestaurantForm.Result.Valid).fields.openingHours
        assertEquals("Mo-Fr 12:00-14:30", hours("lu-ve 12h-14h30"))
        assertEquals("Fermé en août", hours("  Fermé en août "))
        assertEquals("", hours(""))
        assertTrue(RestaurantForm.validate(RestaurantDraft(name = "A", openingHours = "x".repeat(201))) is RestaurantForm.Result.Invalid)
    }

    @Test
    fun `a tag is added then removed from the typed text, whatever its case`() {
        assertEquals("brunch, Terrasse", Tags.toggle("brunch", "Terrasse"))
        assertEquals("brunch", Tags.toggle("brunch, terrasse", "Terrasse"))
        assertEquals("Terrasse", Tags.toggle("", "Terrasse"))
        assertEquals(true, Tags.contains(" TERRASSE ", "Terrasse"))
        assertEquals(listOf("Café"), Tags.parse("Café, cafe, CAFÉ"))
        assertEquals("brunch", Tags.toggle("brunch, café", "Cafe"))
        assertEquals(false, Tags.contains("grande terrasse", "Terrasse"))
    }
}
