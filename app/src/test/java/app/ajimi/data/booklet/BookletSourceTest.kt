package app.ajimi.data.booklet

import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.VisitRepository
import app.ajimi.domain.booklet.BookletDish
import app.ajimi.domain.dish.DishFields
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitDate
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Ce que contient un livret (AJI-165), avec une vraie base. Lieux inventés. */
@RunWith(RobolectricTestRunner::class)
class BookletSourceTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val ratings = RatingWriter(phone.db.visitDao(), phone.session)
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, ratings)
    private val dishes =
        DishRepository(phone.db.dishDao(), phone.session, ratings, DishWishRepository(phone.db.dishWishDao(), phone.session))
    private val lists = ThemeListRepository(phone.db.themeListDao(), phone.session)
    private val source = with(phone.db) {
        BookletSource(lists, visits, dishes, restaurantDao(), visitDao(), photoDao(), memberDao())
    }

    @AfterTest
    fun close() = phone.close()

    private suspend fun resto(name: String) =
        restaurants.save(null, RestaurantFields(name, "1 rue A", "Centre", "Thaï", 2, emptyList(), "", "note privée"))

    private suspend fun visit(resto: String, date: LocalDate?) =
        visits.save(null, resto, VisitFields(date?.toEpochDay() ?: VisitDate.UNKNOWN, null, "commentaire privé"))

    @Test
    fun `a list has its places with every visit, a year only that year's`() = runTest {
        phone.start()
        phone.session.patch(EntityType.MEMBER, phone.memberId, mapOf("name" to JsonPrimitive("Alex")))
        val zoe = resto("Zoé")
        val alba = resto("Alba")
        resto("Ailleurs")
        val list = lists.findOrCreate("Tokyo 2027")!!
        listOf(zoe, alba).forEach { lists.setLists(it, setOf(list)) }
        val old = visit(zoe, LocalDate.of(2025, 12, 31))
        val recent = visit(zoe, LocalDate.of(2026, 1, 1))
        visit(alba, LocalDate.of(2026, 5, 1))
        visit(alba, null)
        visits.rate(recent, 8)
        val ramen = dishes.save(null, recent, DishFields("Ramen", ""))
        dishes.rate(ramen, 9)
        phone.session.patch(EntityType.PHOTO, "p", mapOf("visitId" to JsonPrimitive(old), "sha256" to JsonPrimitive("a".repeat(64))))

        val whole = source.ofList(list, "Tokyo 2027")
        assertEquals(listOf("Alba", "Zoé"), whole.places.map { it.name })
        assertEquals(4 to 1, whole.visits to whole.photos)
        assertEquals("Thaï · €€ · Centre", whole.places.last().details)

        val year = source.ofYear(2026, "Notre année 2026")
        assertEquals(listOf("Zoé", "Alba"), year.places.map { it.name }, "dans l'ordre des visites")
        val only = year.places.first().visits.single()
        assertEquals(listOf("Alex" to 8), only.scores)
        assertEquals(listOf(BookletDish("Ramen", 9.0)), only.dishes)
        assertEquals(1, year.places.last().visits.size, "sans date : pas de cette année")
        assertEquals(0, year.photos)
        assertEquals(false, "privé" in "$whole $year")
    }

    /** AJI-175 */
    @Test
    fun `a visit with only its year is in that year's booklet`() = runTest {
        phone.start()
        val zoe = resto("Zoé")
        visits.save(null, zoe, VisitFields(VisitDate.UNKNOWN, null, "", year = 2022))
        visit(zoe, LocalDate.of(2023, 2, 1))
        val only = source.ofYear(2022, "2022").places.single().visits.single()
        assertEquals(VisitDate.UNKNOWN to 2022, only.epochDay to only.year)
        assertEquals(1, source.ofYear(2023, "2023").visits)
    }
}
