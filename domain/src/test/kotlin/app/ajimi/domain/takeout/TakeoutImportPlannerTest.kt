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
            existing = emptyList(),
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
            existing = emptyList(),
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
        assertEquals(ListDestination.IGNORE, TakeoutImportPlanner.guess("Mid"))
        assertEquals(ListDestination.IGNORE, TakeoutImportPlanner.guess("Adresses favorites"))
    }

    @Test
    fun `ignored lists bring nothing`() {
        val plan = TakeoutImportPlanner.plan(listOf(list(place("A", 1)) to ListDestination.IGNORE), emptyList())
        assertTrue(plan.isEmpty)
    }

    @Test
    fun `a second import creates nothing`() {
        val existing = listOf(ExistingRestaurant("r1", "A", place("A", 1).url, tried = true))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("A", 1)) to ListDestination.TRIED), existing)
        assertTrue(plan.isEmpty)
        assertEquals(1, plan.alreadyPresent)
    }

    @Test
    fun `an existing restaurant still to try is marked tried by a tried list`() {
        val existing = listOf(ExistingRestaurant("r1", "A", place("A", 1).url, tried = false))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("A", 1)) to ListDestination.TRIED), existing)
        assertEquals(listOf("r1"), plan.toMarkTried)
        assertEquals(0, plan.alreadyPresent)
        assertTrue(plan.toCreate.isEmpty())
    }

    @Test
    fun `a restaurant typed by hand is recognised by its name`() {
        val existing = listOf(ExistingRestaurant("r1", "Chez Lu", "https://maps.app.goo.gl/x", tried = false))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("chez lu", 7)) to ListDestination.TO_TRY), existing)
        assertTrue(plan.toCreate.isEmpty())
        assertEquals(1, plan.alreadyPresent)
    }

    @Test
    fun `two places with the same name but different CIDs stay apart`() {
        val existing = listOf(ExistingRestaurant("r1", "Pizza", place("Pizza", 1).url, tried = false))
        val plan = TakeoutImportPlanner.plan(listOf(list(place("Pizza", 2)) to ListDestination.TO_TRY), existing)
        assertEquals(1, plan.toCreate.size)
    }
}
