package app.ajimi.domain.takeout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TakeoutImportPlannerTest {

    private fun place(name: String, cid: Int?, note: String = "") = SavedPlace(
        name = name,
        url = if (cid != null) {
            "https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x1:0x${cid.toString(16)}"
        } else {
            "https://www.google.com/maps/search/x"
        },
        note = note,
        key = if (cid != null) "cid:$cid" else "name:${name.lowercase()}",
    )

    private fun list(vararg places: SavedPlace) = SavedList("liste", places.toList(), 0)

    @Test
    fun `new places are created in the chosen list`() {
        val plan = TakeoutImportPlanner.plan(
            listOf(list(place("A", 1)) to ListDestination.TO_TRY, list(place("B", 2)) to ListDestination.TRIED),
            NotebookPlaces(),
        )
        assertEquals(listOf("A" to false, "B" to true), plan.toCreate.map { it.place.name to it.tried })
        assertEquals(1, plan.newTried)
        assertEquals(1, plan.newToTry)
    }

    @Test
    fun `a place in two lists is created once, tried wins and the note is kept`() {
        val plan = TakeoutImportPlanner.plan(
            listOf(
                list(place("A", 1)) to ListDestination.TO_TRY,
                list(place("A", 1, note = "super")) to ListDestination.TRIED,
            ),
            NotebookPlaces(),
        )
        assertEquals(1, plan.toCreate.size)
        assertTrue(plan.toCreate.single().tried)
        assertEquals("super", plan.toCreate.single().place.note)
    }

    @Test
    fun `the destination is guessed from the list name`() {
        assertEquals(ListDestination.TO_TRY, TakeoutImportPlanner.guess("À visiter"))
        assertEquals(ListDestination.TO_TRY, TakeoutImportPlanner.guess("Want to go"))
        assertEquals(ListDestination.TRIED, TakeoutImportPlanner.guess("Lieu visité et validé"))
        assertEquals(ListDestination.TRIED, TakeoutImportPlanner.guess("Validé"))
        assertEquals(ListDestination.TRIED, TakeoutImportPlanner.guess("Restos testés"))
        assertEquals(ListDestination.IGNORE, TakeoutImportPlanner.guess("Mid"))
        assertEquals(ListDestination.IGNORE, TakeoutImportPlanner.guess("Adresses favorites"))
    }

    @Test
    fun `a list name is read by whole words, negations first`() {
        listOf("Pas encore testé", "Jamais visité", "Non testés", "À re-tester", "À retester", "Not visited yet", "Haven't tried")
            .forEach { assertEquals(ListDestination.TO_TRY, TakeoutImportPlanner.guess(it), it) }
        listOf("Bars parfaits", "Contestés", "Vidéos").forEach { assertEquals(ListDestination.IGNORE, TakeoutImportPlanner.guess(it), it) }
        assertEquals(ListDestination.TRIED, TakeoutImportPlanner.guess("Testé, pas aimé"))
    }

    @Test
    fun `ignored lists bring nothing`() {
        val plan = TakeoutImportPlanner.plan(listOf(list(place("A", 1)) to ListDestination.IGNORE), NotebookPlaces())
        assertTrue(plan.isEmpty)
    }

    @Test
    fun `a second import creates nothing`() {
        val existing = NotebookPlaces(listOf(ExistingRestaurant("r1", "A", place("A", 1).url, tried = true)))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("A", 1)) to ListDestination.TRIED), existing)
        assertTrue(plan.isEmpty)
        assertEquals(1, plan.alreadyPresent)
    }

    @Test
    fun `an existing restaurant still to try is marked tried by a tried list`() {
        val existing = NotebookPlaces(listOf(ExistingRestaurant("r1", "A", place("A", 1).url, tried = false)))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("A", 1)) to ListDestination.TRIED), existing)
        assertEquals(listOf("r1"), plan.toMarkTried)
        assertEquals(0, plan.alreadyPresent)
        assertTrue(plan.toCreate.isEmpty())
    }

    @Test
    fun `a restaurant typed by hand is recognised by its name`() {
        val existing = NotebookPlaces(listOf(ExistingRestaurant("r1", "Chez Lu", "https://maps.app.goo.gl/x", tried = false)))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("chez lu", 7)) to ListDestination.TO_TRY), existing)
        assertTrue(plan.toCreate.isEmpty())
        assertEquals(1, plan.alreadyPresent)
    }

    @Test
    fun `two places with the same name but different CIDs stay apart`() {
        val existing = NotebookPlaces(listOf(ExistingRestaurant("r1", "Pizza", place("Pizza", 1).url, tried = false)))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("Pizza", 2)) to ListDestination.TO_TRY), existing)
        assertEquals(1, plan.toCreate.size)
    }

    // Deux cases S2, à Paris et à Lyon.
    private val inParis = "https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x47e66e2964e34e2d:0xa1"
    private val inLyon = "https://www.google.com/maps/place/x/data=!4m2!3m1!1s0x47f4ea516ae88797:0xa2"

    private fun saved(url: String) = SavedPlace("Big Fernand", url, "", GoogleSavedLists.placeKey(url, "Big Fernand"))

    private fun typed(latitude: Double? = null, longitude: Double? = null) = NotebookPlaces(
        listOf(ExistingRestaurant("r1", "Big Fernand", "", tried = false, latitude = latitude, longitude = longitude)),
    )

    @Test
    fun `the same name in another city is another restaurant`() {
        val lists = listOf(list(saved(inParis), saved(inLyon)) to ListDestination.TRIED)
        val plan = TakeoutImportPlanner.plan(lists, typed(48.8566, 2.3522))
        assertEquals(listOf(inLyon), plan.toCreate.map { it.place.url })
        assertEquals(listOf("r1"), plan.toMarkTried)
        assertTrue(plan.questions.isEmpty())
    }

    @Test
    fun `without a position, the same name is a question`() {
        val lists = listOf(list(saved(inLyon)) to ListDestination.TRIED)
        val asked = TakeoutImportPlanner.plan(lists, typed())
        assertTrue(asked.questions.single().same)
        assertEquals(listOf("r1"), asked.toMarkTried)

        val other = TakeoutImportPlanner.plan(lists, typed(), mapOf(saved(inLyon).key to false))
        assertEquals(listOf(inLyon), other.toCreate.map { it.place.url })
        assertTrue(other.toMarkTried.isEmpty())
        assertEquals(false, other.questions.single().same)
    }

    @Test
    fun `two places of a list are not both the same card`() {
        val lists = listOf(list(saved(inParis), saved(inLyon)) to ListDestination.TO_TRY)
        val plan = TakeoutImportPlanner.plan(lists, typed())
        assertEquals(listOf(true, false), plan.questions.map { it.same })
        assertEquals(listOf(inLyon), plan.toCreate.map { it.place.url })
    }

    @Test
    fun `a place without CID is recognised by its link`() {
        val place = place("Pizza", null)
        val notebook = NotebookPlaces(listOf(ExistingRestaurant("r1", "Renommé", place.url, tried = false)))
        val plan = TakeoutImportPlanner.plan(listOf(list(place) to ListDestination.TO_TRY), notebook)
        assertTrue(plan.isEmpty && plan.questions.isEmpty())
        assertEquals(1, plan.alreadyPresent)
    }

    @Test
    fun `a discarded place is counted, not created again`() {
        val notebook = NotebookPlaces(discardedUrls = setOf(place("Hôtel", 1).url))
        val lists = listOf(
            list(place("Hôtel", 1), place("B", 2)) to ListDestination.TRIED,
            list(place("Hôtel", 1)) to ListDestination.TO_TRY,
        )
        val plan = TakeoutImportPlanner.plan(lists, notebook)
        assertEquals(listOf("B"), plan.toCreate.map { it.place.name })
        assertEquals(1, plan.discarded)
    }
}
