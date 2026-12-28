package app.ajimi.data.dish

import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.NoTransports
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.data.local.DishWishEntity
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.dish.DishFields
import app.ajimi.domain.dish.DishWishes
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitFields
import app.ajimi.sync.InMemorySyncBackend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Les envies de plats (AJI-98), de bout en bout : partagées, et retirées une fois le plat goûté, sur l'autre téléphone. */
@RunWith(RobolectricTestRunner::class)
class DishWishSyncTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val folder = InMemorySyncBackend()

    @AfterTest
    fun close() = phone.close()

    private fun folderOnly() = object : NoTransports() {
        override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
    }

    private fun wishes(on: TestNotebook) = DishWishRepository(on.db.dishWishDao(), on.session)

    @Test
    fun `a wish noted on one phone goes away when the other one tastes the dish`() = runTest {
        phone.start()
        val resto = RestaurantRepository(phone.db.restaurantDao(), phone.session)
            .save(null, RestaurantFields("Resto inventé", "", "", "", null, emptyList(), "", ""))
        val mine = wishes(phone)
        assertTrue(mine.add(resto, "Gyōza"))
        assertTrue(mine.add(resto, "gyoza"), "déjà là : pas de doublon")
        assertTrue(mine.add(resto, "Ramen au miso"))
        assertFalse(mine.add(resto, "   "))
        assertEquals(listOf("Gyōza", "Ramen au miso"), mine.observe(resto).first().map { it.name })
        assertTrue(phone.syncRunner(folderOnly()).run())

        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            assertTrue(other.syncRunner(folderOnly()).run())
            assertEquals(2, wishes(other).observe(resto).first().size)
            val visits = VisitRepository(other.db.visitDao(), other.session, RatingWriter(other.db.visitDao(), other.session))
            val dishes = DishRepository(other.db.dishDao(), other.session, RatingWriter(other.db.visitDao(), other.session), wishes(other))
            val visit = visits.save(null, resto, VisitFields(20_000, null, ""))
            assertEquals(2, wishes(other).observe(resto).first().size, "rien ne part avant le plat")
            dishes.save(null, visit, DishFields("GYOZA", ""))
            assertEquals(listOf("Ramen au miso"), wishes(other).observe(resto).first().map { it.name })
            assertTrue(other.syncRunner(folderOnly()).run())
        }

        assertTrue(phone.syncRunner(folderOnly()).run())
        assertEquals(listOf("Ramen au miso"), mine.observe(resto).first().map { it.name })
        val ramen = mine.observe(resto).first().single()
        mine.remove(ramen.id)
        assertTrue(mine.observe(resto).first().isEmpty())
        assertTrue(mine.add(resto, "Ramen au miso"), "une envie retirée peut revenir")
        assertEquals(1, mine.observe(resto).first().size)
    }

    /** AJI-141 : か et が avaient la même clé, donc le même id. */
    @Test
    fun `a wish written with the former id is still found, and does not hide another dish`() = runTest {
        phone.start()
        val resto = RestaurantRepository(phone.db.restaurantDao(), phone.session)
            .save(null, RestaurantFields("Resto inventé", "", "", "", null, emptyList(), "", ""))
        val former = DishWishEntity(DishWishes.idFor(resto, "かき"), restaurantId = resto, name = "がき", createdAt = 1)
        phone.session.save(EntityType.DISH_WISH, former.id, null, former, DishWishEntity.serializer())
        val mine = wishes(phone)
        assertTrue(mine.add(resto, "がき"), "déjà là : pas de doublon")
        assertTrue(mine.add(resto, "かき"))
        assertEquals(setOf("がき", "かき"), mine.observe(resto).first().map { it.name }.toSet())

        val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
        val visit = visits.save(null, resto, VisitFields(20_000, null, ""))
        mine.tasted(visit, "がき")
        assertEquals(listOf("かき"), mine.observe(resto).first().map { it.name })
    }
}
