package app.ajimi.data.takeout

import app.ajimi.data.DuplicateRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.data.backup.BackupCsv
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.takeout.GoogleSavedLists
import app.ajimi.domain.takeout.ListDestination
import app.ajimi.domain.takeout.NewRestaurant
import app.ajimi.domain.takeout.RestaurantTable
import app.ajimi.domain.takeout.SavedList
import app.ajimi.domain.takeout.SavedPlace
import app.ajimi.domain.takeout.TakeoutImportPlan
import app.ajimi.domain.takeout.TakeoutImportPlanner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** L'import Takeout écrit par paquets, chacun en une transaction (AJI-92). Lieux inventés. */
@RunWith(RobolectricTestRunner::class)
class TakeoutImporterTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val importer = TakeoutImporter(restaurants, visits, phone.session)

    @AfterTest
    fun close() = phone.close()

    @Test
    fun `a large import is written in chunks, with one sync request`() = runTest {
        phone.start()
        val plan = TakeoutImportPlan(
            toCreate = (1..230).map { NewRestaurant(SavedPlace("Lieu $it", "https://example.test/$it", "", "k$it"), tried = it % 2 == 0) },
            toMarkTried = emptyList(),
            alreadyPresent = 0,
        )
        val progress = mutableListOf<Pair<Int, Int>>()
        val requests = phone.syncRequests
        importer.apply(plan) { done, total -> progress += done to total }

        assertEquals(listOf(100 to 230, 200 to 230, 230 to 230), progress)
        val lists = restaurants.observeLists().first()
        assertEquals(115, lists.tried.size)
        assertEquals(115, lists.toTry.size)
        assertEquals(requests + 1, phone.syncRequests)
    }

    private fun saved(name: String, cid: Int) = "https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x1:0x${cid.toString(16)}"
        .let { SavedPlace(name, it, "", GoogleSavedLists.placeKey(it, name)) }

    private suspend fun plan(places: List<SavedPlace>) =
        TakeoutImportPlanner.plan(listOf(SavedList("À tester", places, 0) to ListDestination.TO_TRY), importer.notebook())

    @Test
    fun `importing again after deletions brings nothing back`() = runTest {
        phone.start()
        val places = listOf(saved("Resto", 1), saved("Hôtel", 2), saved("Musée", 3))
        importer.apply(plan(places)) { _, _ -> }
        restaurants.observeLists().first().toTry.map { it.restaurant }.filter { it.name != "Resto" }.forEach { restaurants.delete(it.id) }

        val again = plan(places + saved("Nouveau", 4))
        assertEquals(listOf("Nouveau"), again.toCreate.map { it.place.name })
        assertEquals(2, again.discarded)
        assertEquals(1, again.alreadyPresent)
    }

    @Test
    fun `a merged card is still in the notebook, until the one that replaced it is deleted`() = runTest {
        phone.start()
        val places = listOf(saved("Takara", 1), saved("Restaurant Takara", 2), saved("Takara Paris", 3))
        importer.apply(plan(places)) { _, _ -> }
        val ids = restaurants.observeLists().first().toTry.associate { it.restaurant.name to it.restaurant.id }
        val duplicates = DuplicateRepository(phone.db.duplicateDao(), phone.db.restaurantDao(), phone.session)
        duplicates.merge(ids.getValue("Restaurant Takara"), ids.getValue("Takara"))
        duplicates.merge(ids.getValue("Takara Paris"), ids.getValue("Restaurant Takara"))

        val merged = plan(places)
        assertEquals(0, merged.toCreate.size)
        assertEquals(1, merged.alreadyPresent)
        assertEquals(0, merged.discarded)

        restaurants.delete(ids.getValue("Takara Paris"))
        val deleted = plan(places)
        assertEquals(0, deleted.toCreate.size)
        assertEquals(3, deleted.discarded)
    }

    /** AJI-165 : le fichier de la sauvegarde, relu tel quel, ici puis dans un autre carnet. */
    @Test
    fun `the notebook's own spreadsheet comes back without a duplicate, and fills another notebook`() = runTest {
        phone.start()
        val cards = listOf(
            RestaurantFields(
                "Chez Lu", "1 rue A; au fond", "Centre", "Thaï", 2, listOf("terrasse", "calme"), "Zoé", "Midi\nou soir",
                sourceUrl = "https://exemple.test/lu", latitude = 40.75, longitude = -73.98,
                openingHours = "Mo-Fr 12:00-14:30", status = PlaceStatus.WORKS,
                phone = "+33 4 00 00 00 00", bookingUrl = "https://exemple.test/r",
                closures = listOf("2027-08-01/2027-08-15", "2027-12-24/2027-12-24"),
                diets = listOf("gluten_free", "vegan"),
            ),
            RestaurantFields("=Pizza", "1 rue B", "", "", null, emptyList(), "", ""),
            RestaurantFields("=Pizza", "2 rue C", "", "", null, emptyList(), "", ""),
            RestaurantFields("Rien d'autre", "", "", "", null, emptyList(), "", ""),
            RestaurantFields("Quartier seul", "", "Presqu'île", "", null, emptyList(), "", "'note"),
        )
        cards.forEach { restaurants.save(null, it) }
        val csv = BackupCsv(emptyList(), phone.db.backupDao().restaurants(), emptyList(), emptyList(), emptyList()).restaurants()
        val list = RestaurantTable.parseAny("restaurants.csv", csv)!!

        val here = TakeoutImportPlanner.plan(listOf(list to TakeoutImportPlanner.guess(list)), importer.notebook())
        assertTrue(here.isEmpty && here.questions.isEmpty())
        assertEquals(cards.size, here.alreadyPresent)

        TestNotebook(UuidV7.generate(), UuidV7.generate()).use { other ->
            other.start()
            val theirs = RestaurantRepository(other.db.restaurantDao(), other.session)
            val visits = VisitRepository(other.db.visitDao(), other.session, RatingWriter(other.db.visitDao(), other.session))
            val there = TakeoutImporter(theirs, visits, other.session)
            there.apply(TakeoutImportPlanner.plan(listOf(list to ListDestination.TO_TRY), there.notebook())) { _, _ -> }
            val blank = { r: RestaurantEntity -> r.copy(id = "", createdAt = 0) }
            assertEquals(
                phone.db.backupDao().restaurants().map(blank).toSet(),
                other.db.backupDao().restaurants().map(blank).toSet(),
            )
            assertEquals(cards.size, other.db.backupDao().restaurants().size)
        }
    }
}
