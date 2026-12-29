package app.ajimi.ui.stats

import android.content.Context
import androidx.room.Room
import app.ajimi.data.local.AjimiDatabase
import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.domain.restaurant.RestaurantShare
import app.ajimi.domain.stats.YearLine
import app.ajimi.ui.restaurant.ShareColors
import app.ajimi.ui.restaurant.ShareRestaurant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** « Notre année » (AJI-101), de la base Room jusqu'à l'image partagée. */
@RunWith(RobolectricTestRunner::class)
class YearReviewStateTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, AjimiDatabase::class.java).allowMainThreadQueries().build()
    private val entities = db.entityDao()
    private val visits = db.visitDao()

    @AfterTest
    fun close() = db.close()

    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    private suspend fun visit(
        id: String,
        restaurant: String,
        date: Long,
        price: Long? = null,
        score: Int? = null,
        deleted: Boolean = false,
    ) {
        entities.upsert(VisitEntity(id, restaurant, date, price, deletedAt = if (deleted) 1L else null))
        score?.let { entities.upsert(RatingEntity("r-$id", RatingEntity.TARGET_VISIT, id, "me", it)) }
    }

    private suspend fun state(selected: Int? = null) = yearReviewState(
        visits.observeAllForStats().first(),
        visits.observeAllVisitRatings().first(),
        visits.observeAllDishesForStats().first(),
        visits.observeAllDishRatings().first(),
        selected,
    )

    private suspend fun fill() {
        entities.upsert(RestaurantEntity("lu", "Lu", cuisine = "Japonais"))
        entities.upsert(RestaurantEntity("za", "Za", cuisine = "Italien"))
        visit("v1", "lu", day(2025, 5, 3), 3000, 8)
        visit("v2", "lu", day(2026, 2, 1), 4000, 9)
        visit("v3", "za", day(2026, 2, 8), null, 7)
        visit("v4", "za", day(2026, 9, 9), 9900, 2, deleted = true)
        entities.upsert(DishEntity("d1", "v2", "Ramen"))
        entities.upsert(DishEntity("d2", "v3", "Tiramisu"))
        entities.upsert(DishEntity("d3", "v4", "Plat effacé"))
        entities.upsert(RatingEntity("r-d1", RatingEntity.TARGET_DISH, "d1", "me", 9))
        entities.upsert(RatingEntity("r-d2", RatingEntity.TARGET_DISH, "d2", "me", 10))
        entities.upsert(RatingEntity("r-d3", RatingEntity.TARGET_DISH, "d3", "me", 10))
    }

    @Test
    fun `the most recent year is shown first, deleted visits and their dishes left out`() = runTest {
        fill()
        val state = state()
        assertEquals(listOf(2026, 2025), state.years)
        val review = state.review!!
        assertEquals(2026, review.year)
        assertEquals(2, review.visits)
        assertEquals(1, review.discoveries, "Lu était connu depuis 2025")
        assertEquals("Tiramisu", review.dish?.name)
        assertEquals(4000L, review.totalSpentCents)
    }

    @Test
    fun `another year can be chosen, and an unknown one falls back to the latest`() = runTest {
        fill()
        assertEquals(2025, state(2025).review!!.year)
        assertEquals(2026, state(1999).review!!.year)
    }

    @Test
    fun `a notebook without dated visits has no review`() = runTest {
        entities.upsert(RestaurantEntity("lu", "Lu"))
        visit("v1", "lu", 0, score = 8)
        val state = state()
        assertTrue(state.years.isEmpty())
        assertNull(state.review)
    }

    @Test
    fun `the review reads well and draws as a shareable image`() = runTest {
        fill()
        val review = state().review!!
        assertEquals("Notre année 2026", YearReviewText.title(context, review))
        val figures = YearReviewText.figures(context, review)
        assertEquals("2 visites · 2 restos, dont 1 découverte", figures.first())
        assertTrue(figures.any { it == "Cuisine préférée : Italien" || it == "Cuisine préférée : Japonais" })
        assertTrue("Mois le plus gourmand : février (2 visites)" in figures, figures.toString())
        assertEquals(listOf("1. Lu — 9/10", "2. Za — 7/10"), YearReviewText.top(context, review))
        assertEquals("Tiramisu chez Za — 10/10", YearReviewText.dish(context, review))

        val bitmap = YearReviewText.render(context, review, ShareColors(0, 1, 2, 3, 4))
        assertEquals(1080, bitmap.width)
        assertTrue(bitmap.height > 600)
    }

    @Test
    fun `each year reads as a line, the current one marked as unfinished`() = runTest {
        fill()
        val lines = state().comparison.lines
        assertEquals(listOf("2026 · en cours", "2025"), lines.map { YearLineText.title(context, it, 2026) })
        assertEquals("2 visites · 2 restos, dont 1 découverte", YearLineText.details(context, lines[0]).first())
        assertEquals("Note moyenne : 8/10", YearLineText.details(context, lines[0]).last())
        assertEquals(3, YearLineText.details(context, lines[1]).size)
        assertEquals(listOf("Aucune visite"), YearLineText.details(context, YearLine(2027, 0, 0, 0, 0, 0, null)))
    }

    @Test
    fun `a restaurant card still draws, longer with its dishes`() {
        val colors = ShareColors(0, 1, 2, 3, 4)
        val bare = ShareRestaurant.render(context, RestaurantShare("Lu", "", "", null, emptyList(), null), colors)
        val full = ShareRestaurant.render(
            context,
            RestaurantShare("Lu", "Japonais", "1 rue A", "9", listOf("Ramen", "Gyoza"), null),
            colors,
        )
        assertEquals(1080, full.width)
        assertTrue(full.height > bare.height)
    }
}
