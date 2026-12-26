package app.ajimi.data.trash

import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.DuplicateRepository
import app.ajimi.data.NoTransports
import app.ajimi.data.OutingRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.TrashRepository
import app.ajimi.data.UndoInbox
import app.ajimi.data.VisitRepository
import app.ajimi.data.local.PhotoEntity
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.dish.DishFields
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.outing.OutingFields
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.VisitFields
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.Sha256
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** La corbeille et « Annuler » (AJI-155), sur de vraies bases. Données inventées. */
@RunWith(RobolectricTestRunner::class)
class TrashTest {
    private val folder = InMemorySyncBackend()
    private val notebook = UuidV7.generate()
    private val mine = Phone()
    private val other = Phone()

    @AfterTest
    fun close() {
        mine.book.close()
        other.book.close()
    }

    private inner class Phone {
        val book = TestNotebook(notebook, UuidV7.generate())
        private val db = book.db
        private val ratings = RatingWriter(db.visitDao(), book.session)
        val restaurants = RestaurantRepository(db.restaurantDao(), book.session)
        val visits = VisitRepository(db.visitDao(), book.session, ratings)
        val wishes = DishWishRepository(db.dishWishDao(), book.session)
        val dishes = DishRepository(db.dishDao(), book.session, ratings, wishes)
        val outings = OutingRepository(db.outingDao(), book.session)
        val people = PersonRepository(db.personDao(), book.session)
        val lists = ThemeListRepository(db.themeListDao(), book.session)
        val duplicates = DuplicateRepository(db.duplicateDao(), db.restaurantDao(), book.session)
        val trash = TrashRepository(db.trashDao(), book.session)
        val undo = UndoInbox(trash)

        suspend fun resto(name: String) = restaurants.save(null, RestaurantFields(name, "", "", "", null, emptyList(), "", ""))
        suspend fun visit(resto: String) = visits.save(null, resto, VisitFields(20_000, null, "Très bon"))
        suspend fun inTrash() = trash.observe().first().map { it.type to it.row.id }

        suspend fun sync() = assertTrue(
            book.syncRunner(
                object : NoTransports() {
                    override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
                },
            ).run(),
        )
    }

    @Test
    fun `a restored restaurant comes back whole, on both phones`() = runTest {
        mine.book.start()
        other.book.start()
        val resto = mine.resto("Chez Lu")
        val visit = mine.visit(resto)
        mine.visits.rate(visit, 8)
        mine.dishes.save(null, visit, DishFields("Ramen", ""))
        val bytes = "une photo".toByteArray()
        val sha = Sha256.of(bytes)
        mine.book.photos.write(sha, bytes)
        val photo = PhotoEntity(UuidV7.generate(), visit, sha, 10, 10, createdAt = 1)
        mine.book.session.put(EntityType.PHOTO, photo.id, photo, PhotoEntity.serializer())
        mine.sync()
        other.sync()
        assertTrue(other.book.photos.exists(sha))

        mine.restaurants.delete(resto)
        mine.sync()
        other.sync()
        assertNull(other.restaurants.get(resto))
        // Seulement la fiche : ses visites reviennent avec elle, inutile de les proposer une à une.
        assertEquals(listOf(EntityType.RESTAURANT to resto), other.inTrash())

        // Restaurée sur l'autre téléphone que celui qui l'a supprimée.
        other.trash.restore(EntityType.RESTAURANT, resto)
        other.sync()
        mine.sync()
        for (phone in listOf(mine, other)) {
            assertNotNull(phone.restaurants.get(resto))
            val back = phone.visits.observeForRestaurant(resto).first().single()
            assertEquals(listOf(8), back.scores.values.toList())
            assertEquals("Ramen", phone.dishes.observeForRestaurant(resto).first().single().dish.name)
            assertEquals(sha, phone.book.db.photoDao().observeForRestaurant(resto).first().single().sha256)
            assertTrue(phone.book.photos.exists(sha))
            assertTrue(phone.inTrash().isEmpty())
        }
    }

    @Test
    fun `every kind of item can be restored`() = runTest {
        mine.book.start()
        val resto = mine.resto("Chez Lu")
        val visit = mine.visit(resto)
        val second = mine.visit(resto)
        val dish = mine.dishes.save(null, visit, DishFields("Ramen", ""))
        mine.wishes.add(resto, "Gyoza")
        val wish = mine.wishes.observe(resto).first().single().id
        val outing = mine.outings.save(null, OutingFields(resto, "Anniversaire", 20_500, 1_200, "", null))
        val person = assertNotNull(mine.people.findOrCreate("Camille"))
        val list = assertNotNull(mine.lists.findOrCreate("Tokyo"))
        val photo = PhotoEntity(UuidV7.generate(), visit, Sha256.of(byteArrayOf(1)), 10, 10, createdAt = 1)
        mine.book.session.put(EntityType.PHOTO, photo.id, photo, PhotoEntity.serializer())

        val now = System.currentTimeMillis()
        mine.visits.delete(second)
        mine.dishes.delete(dish)
        mine.wishes.remove(wish)
        mine.outings.delete(outing)
        mine.people.delete(person)
        mine.lists.delete(list)
        mine.book.session.patch(
            EntityType.PHOTO,
            photo.id,
            mapOf("deletedAt" to JsonPrimitive(now)),
        )

        val found = mine.trash.observe().first()
        assertEquals(TrashRepository.TYPES - EntityType.RESTAURANT, found.map { it.type }, "un de chaque, dans l'ordre")
        assertEquals("Chez Lu", found.first { it.type == EntityType.VISIT }.row.restaurantName)
        assertEquals(photo.sha256, found.first { it.type == EntityType.PHOTO }.row.sha256)
        found.forEach { mine.trash.restore(it.type, it.row.id) }
        assertTrue(mine.inTrash().isEmpty())
        assertEquals(2, mine.visits.observeForRestaurant(resto).first().size)
        assertEquals("Anniversaire", assertNotNull(mine.outings.get(outing)).title)
        assertEquals(listOf("Tokyo"), mine.lists.observeLists().first().map { it.name })
        assertEquals(listOf("Camille"), mine.people.observeAll().first().map { it.name })
    }

    @Test
    fun `what cannot or need not be restored is not offered`() = runTest {
        mine.book.start()
        val now = System.currentTimeMillis()
        val old = mine.resto("Ancien")
        mine.restaurants.delete(old, now - 31 * DAY)
        val recent = mine.resto("Récent")
        mine.restaurants.delete(recent, now - 29 * DAY)

        // Fusionnée : la restaurer viderait la fiche gardée à la synchro suivante.
        val kept = mine.resto("Bistrot")
        val merged = mine.resto("Le Bistrot")
        assertTrue(mine.duplicates.merge(kept, merged))
        // Goûtée : l'envie n'a pas été supprimée par erreur.
        mine.wishes.add(kept, "Gyoza")
        mine.dishes.save(null, mine.visit(kept), DishFields("gyoza", ""))

        val item = mine.trash.observe().first().single()
        assertEquals(recent, item.row.id)
        assertEquals(1, item.daysLeft)
    }

    @Test
    fun `undo restores the last deletion, and only that one`() = runTest {
        mine.book.start()
        val first = mine.resto("Premier")
        val second = mine.resto("Second")
        mine.undo.deleting(EntityType.RESTAURANT, first) { mine.restaurants.delete(first) }
        val stale = assertNotNull(mine.undo.pending.value)
        mine.undo.deleting(EntityType.RESTAURANT, second) { mine.restaurants.delete(second) }

        mine.undo.done(stale)
        val last = assertNotNull(mine.undo.pending.value, "un ancien message qui disparaît n'efface pas le nouveau")
        last.run()
        mine.undo.done(last)
        assertNull(mine.undo.pending.value)
        assertNotNull(mine.restaurants.get(second))
        assertEquals(listOf(EntityType.RESTAURANT to first), mine.inTrash())
    }

    @Test
    fun `a score changed or removed by mistake comes back in one tap`() = runTest {
        mine.book.start()
        val visit = mine.visit(mine.resto("Chez Lu"))
        mine.visits.rate(visit, 8)
        listOf(3, null).forEach { mistake ->
            mine.undo.rating(removed = mistake == null, restore = { mine.visits.rate(visit, 8) }) { mine.visits.rate(visit, mistake) }
            assertEquals(mistake, mine.visits.myScore(visit))
            assertNotNull(mine.undo.pending.value).run()
            assertEquals(8, mine.visits.myScore(visit))
        }
    }

    @Test
    fun `undo is offered even if the screen closes during the deletion`() = runTest {
        mine.book.start()
        val id = mine.resto("Chez Personne")
        // La fiche supprimée ferme son écran, qui annule ses tâches avant la fin de celle-ci.
        lateinit var screen: Job
        screen = launch {
            mine.undo.deleting(EntityType.RESTAURANT, id) {
                mine.restaurants.delete(id)
                screen.cancel()
                yield()
            }
        }
        screen.join()

        assertNotNull(mine.undo.pending.value).run()
        assertNotNull(mine.restaurants.get(id))
    }

    private companion object {
        const val DAY = 24L * 60 * 60 * 1000
    }
}
