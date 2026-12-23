package app.ajimi.data.duplicate

import app.ajimi.data.DishRepository
import app.ajimi.data.DishWishRepository
import app.ajimi.data.DuplicateRepository
import app.ajimi.data.NoTransports
import app.ajimi.data.OutingRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.TonightVoteRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.dish.DishFields
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.outing.OutingFields
import app.ajimi.domain.restaurant.DuplicateReason
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.tonight.TonightVotes
import app.ajimi.domain.visit.VisitFields
import app.ajimi.sync.InMemorySyncBackend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** La fusion de deux fiches (AJI-57), de bout en bout entre deux téléphones. Des restos inventés. */
@RunWith(RobolectricTestRunner::class)
class DuplicateMergeSyncTest {
    private val folder = InMemorySyncBackend()
    private val mine = Phone(TestNotebook(UuidV7.generate(), UuidV7.generate()))
    private val theirs = Phone(TestNotebook(mine.notebook.notebookId, UuidV7.generate()))

    private inner class Phone(val notebook: TestNotebook) {
        private val db = notebook.db
        private val session = notebook.session
        private val ratings = RatingWriter(db.visitDao(), session)
        val restaurants = RestaurantRepository(db.restaurantDao(), session)
        val visits = VisitRepository(db.visitDao(), session, ratings)
        val wishes = DishWishRepository(db.dishWishDao(), session)
        val dishes = DishRepository(db.dishDao(), session, ratings, wishes)
        val lists = ThemeListRepository(db.themeListDao(), session)
        val outings = OutingRepository(db.outingDao(), session)
        val votes = TonightVoteRepository(db.tonightVoteDao(), session)
        val duplicates = DuplicateRepository(db.duplicateDao(), db.restaurantDao(), session)

        suspend fun sync() = assertTrue(
            notebook.syncRunner(
                object : NoTransports() {
                    override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
                },
            ).run(),
        )

        suspend fun resto(name: String, address: String = "", note: String = "") =
            restaurants.save(null, RestaurantFields(name, address, "", "", null, emptyList(), "", note))

        suspend fun visit(resto: String) = visits.save(null, resto, VisitFields(20_000, null, ""))

        suspend fun visitsOf(resto: String) = visits.observeForRestaurant(resto).first().map { it.visit.id }.toSet()

        /** Lus sans passer par la liste des membres, que ces téléphones de test n'ont pas. */
        suspend fun votesNow() = db.duplicateDao().votes(notebook.memberId, TonightVotes.evening(LocalDateTime.now()))
            .flatMap { it.restaurantIds }
    }

    @AfterTest
    fun close() {
        mine.notebook.close()
        theirs.notebook.close()
    }

    private suspend fun start() {
        mine.notebook.start()
        theirs.notebook.start()
    }

    @Test
    fun `a merge keeps everything and reaches the other phone`() = runTest {
        start()
        val kept = mine.resto("Takara", note = "Calme")
        val other = mine.resto("takara", address = "1 rue Inventée", note = "Bon thé")
        val first = mine.visit(kept)
        val second = mine.visit(other)
        val dish = mine.dishes.save(null, second, DishFields("Gyōza", ""))
        mine.visits.rate(second, 8)
        mine.wishes.add(kept, "Ramen")
        mine.wishes.add(other, "ramen")
        mine.wishes.add(other, "Mochi")
        val list = assertNotNull(mine.lists.findOrCreate("Tokyo"))
        mine.lists.setLists(other, setOf(list))
        val outing = mine.outings.save(null, OutingFields(other, "", 30_000, 1200, "", null))
        mine.votes.toggle(kept)
        mine.votes.toggle(other)
        mine.sync()
        theirs.sync()

        val pair = theirs.duplicates.observe().first().pairs.single()
        assertEquals(DuplicateReason.SAME_NAME, pair.reason)
        assertTrue(mine.duplicates.merge(kept, other))
        mine.sync()
        theirs.sync()

        for (phone in listOf(mine, theirs)) {
            assertNull(phone.restaurants.get(other))
            val card = assertNotNull(phone.restaurants.get(kept))
            assertEquals("1 rue Inventée" to "Calme\n\nBon thé", card.address to card.note)
            assertEquals(setOf(first, second), phone.visitsOf(kept))
            assertEquals(second, phone.notebook.db.entityDao().dish(dish)?.visitId)
            assertEquals(8.0, phone.restaurants.observeLists().first().tried.single().averageScore)
            assertEquals(setOf("Ramen", "Mochi"), phone.wishes.observe(kept).first().map { it.name }.toSet())
            assertEquals(listOf("Tokyo"), phone.lists.observeMemberships().first()[kept]?.map { it.name })
            assertEquals(kept, phone.outings.get(outing)?.restaurantId)
            assertTrue(phone.duplicates.observe().first().pairs.isEmpty())
        }
        assertEquals(listOf(kept), mine.votesNow())
        assertFalse(mine.duplicates.merge(kept, other), "déjà fusionnée")
        assertFalse(mine.duplicates.merge(kept, kept))
    }

    @Test
    fun `what the other phone adds offline to the removed card follows it`() = runTest {
        start()
        val kept = mine.resto("Takara")
        val other = mine.resto("Takara")
        mine.sync()
        theirs.sync()
        assertTrue(mine.duplicates.merge(kept, other))
        // Hors ligne, l'autre téléphone ne sait rien de la fusion.
        val visit = theirs.visit(other)
        theirs.wishes.add(other, "Mochi")
        theirs.votes.toggle(other)
        mine.sync()
        theirs.sync()
        assertEquals(setOf(visit), theirs.visitsOf(kept))
        assertEquals(listOf(kept), theirs.votesNow())
        theirs.sync()
        mine.sync()
        assertEquals(setOf(visit), mine.visitsOf(kept))
        assertEquals(listOf("Mochi"), mine.wishes.observe(kept).first().map { it.name })

        // Plus rien à suivre : une synchro de plus n'en demande pas une autre.
        val requests = mine.notebook.syncRequests
        mine.sync()
        assertEquals(requests, mine.notebook.syncRequests)
    }

    @Test
    fun `two opposite merges made offline keep one card with everything`() = runTest {
        start()
        val a = mine.resto("Takara", address = "1 rue Inventée")
        val b = mine.resto("Takara", note = "Calme")
        val visits = setOf(mine.visit(a), mine.visit(b))
        mine.sync()
        theirs.sync()
        assertTrue(mine.duplicates.merge(a, b))
        assertTrue(theirs.duplicates.merge(b, a))
        repeat(3) {
            mine.sync()
            theirs.sync()
        }
        val survivor = minOf(a, b)
        for (phone in listOf(mine, theirs)) {
            assertEquals(listOf(survivor), phone.restaurants.observeLists().first().tried.map { it.restaurant.id })
            assertEquals(visits, phone.visitsOf(survivor))
            assertEquals("1 rue Inventée" to "Calme", phone.restaurants.get(survivor)?.let { it.address to it.note })
        }
    }

    @Test
    fun `a pair said to be different is not proposed again, on either phone, until asked`() = runTest {
        start()
        val busy = mine.resto("Takara")
        mine.resto("Takara")
        mine.visit(busy)
        val pair = mine.duplicates.observe().first().pairs.single()
        assertEquals(busy, pair.suggested.restaurant.id)
        assertFalse(mine.duplicates.wouldCutNote(pair.suggested.restaurant, pair.other.restaurant))
        mine.duplicates.dismiss(pair.pair)
        mine.sync()
        theirs.sync()
        for (phone in listOf(mine, theirs)) {
            val list = phone.duplicates.observe().first()
            assertEquals(0 to 1, list.pairs.size to list.dismissed)
        }
        theirs.duplicates.forgetDismissed()
        assertEquals(1, theirs.duplicates.observe().first().pairs.size)
    }
}
