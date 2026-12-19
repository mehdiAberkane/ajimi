package app.ajimi.domain.cuisine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CuisinesTest {
    /** Applique un changement comme le fait l'app. */
    private class Notebook(var rows: List<CuisineRow> = emptyList(), var uses: List<CuisineUse> = emptyList()) {
        fun apply(change: CuisineChange) = apply {
            (change.added + change.removed).forEach { row -> rows = rows.filter { it.id != row.id } + row }
            uses = uses.map { it.copy(cuisine = change.restaurants[it.restaurantId] ?: it.cuisine) }.filter { it.cuisine.isNotEmpty() }
        }

        val list get() = Cuisines.list(rows, uses)
        val names get() = list.map { it.name }
        fun count(name: String) = list.single { it.name == name }.restaurants
    }

    private fun uses(vararg cuisines: String) = cuisines.mapIndexed { i, c -> CuisineUse("r$i", c) }

    @Test
    fun `the starting list is sorted, without duplicates, and writes nothing`() {
        val names = Notebook().names
        assertEquals(Cuisines.DEFAULTS.toSet(), names.toSet())
        assertEquals(names.size, names.map(Cuisines::key).toSet().size)
        assertEquals(names.sortedBy(Cuisines::key), names)
        assertTrue(Cuisines.add(emptyList(), " JAPONAIS ").isEmpty)
    }

    @Test
    fun `types already written on restaurants are in the list, grouped by accents and case`() {
        val notebook = Notebook(uses = uses("japonais", "Japonais", "peruvien", "Péruvien", "Péruvien", "Japonaise"))
        assertEquals(2, notebook.count("Japonais"))
        assertEquals(3, notebook.count("Péruvien"))
        assertEquals(1, notebook.count("Japonaise"))
        notebook.apply(Cuisines.tidy(notebook.rows, notebook.uses))
        assertEquals(listOf("Japonais", "Japonais", "Péruvien", "Péruvien", "Péruvien", "Japonaise"), notebook.uses.map { it.cuisine })
        assertTrue(Cuisines.tidy(notebook.rows, notebook.uses).isEmpty)
    }

    @Test
    fun `a tie between two spellings is settled the same way on every phone`() {
        val one = uses("Zoulou", "zoulou")
        assertEquals(Cuisines.tidy(emptyList(), one), Cuisines.tidy(emptyList(), one.reversed()))
    }

    @Test
    fun `two phones adding the same type write the same row`() {
        val a = Cuisines.add(emptyList(), "Péruvien").added.single()
        val b = Cuisines.add(emptyList(), "peruvien ").added.single()
        assertEquals(a.id, b.id)
        assertEquals("peruvien", b.name)
    }

    @Test
    fun `an invalid name is refused`() {
        assertTrue(Cuisines.add(emptyList(), "  ").isEmpty)
        assertNull(Cuisines.clean("x".repeat(Cuisines.MAX_LENGTH + 1)))
        assertNull(Cuisines.rename(emptyList(), emptyList(), "Japonais", " "))
    }

    @Test
    fun `renaming updates the restaurants and hides the old name`() {
        val notebook = Notebook(uses = uses("Japonais", "japonais", "Grec"))
        notebook.apply(Cuisines.rename(notebook.rows, notebook.uses, "Japonais", "Nippon")!!)
        assertFalse("Japonais" in notebook.names)
        assertEquals(2, notebook.count("Nippon"))
        assertEquals(1, notebook.count("Grec"))
    }

    @Test
    fun `renaming to an existing type merges both, with the spelling of the list`() {
        val notebook = Notebook(uses = uses("Japonaise", "Japonais"))
        val change = Cuisines.rename(notebook.rows, notebook.uses, "Japonaise", "japonais")!!
        assertTrue(change.added.isEmpty())
        notebook.apply(change)
        assertEquals(2, notebook.count("Japonais"))
        assertFalse("Japonaise" in notebook.names)
    }

    @Test
    fun `renaming only accents or case keeps the same type`() {
        val notebook = Notebook(uses = uses("Thaï"))
        notebook.apply(Cuisines.rename(notebook.rows, notebook.uses, "Thaï", "Thai")!!)
        assertEquals(1, notebook.count("Thai"))
        assertFalse("Thaï" in notebook.names)
        notebook.apply(Cuisines.rename(notebook.rows, notebook.uses, "Thai", "THAÏ")!!)
        assertEquals(1, notebook.rows.size)
        assertEquals(1, notebook.count("THAÏ"))
    }

    @Test
    fun `removing a type replaces it or leaves the restaurants without one`() {
        val notebook = Notebook(uses = uses("Grec", "Turc"))
        notebook.apply(Cuisines.remove(notebook.rows, notebook.uses, "Grec", "Libanais"))
        assertEquals(1, notebook.count("Libanais"))
        notebook.apply(Cuisines.remove(notebook.rows, notebook.uses, "Turc"))
        assertEquals(listOf("Libanais"), notebook.uses.map { it.cuisine })
        assertFalse("Grec" in notebook.names || "Turc" in notebook.names)
    }

    @Test
    fun `a removed type can be added again`() {
        val notebook = Notebook()
        notebook.apply(Cuisines.remove(notebook.rows, notebook.uses, "Grec"))
        notebook.apply(Cuisines.add(notebook.rows, "Grec"))
        assertTrue("Grec" in notebook.names)
        notebook.apply(Cuisines.remove(notebook.rows, notebook.uses, "Grec"))
        assertFalse("Grec" in notebook.names)
    }

    @Test
    fun `a type removed on one phone while the other uses it stays visible`() {
        val notebook = Notebook().apply(Cuisines.remove(emptyList(), emptyList(), "Grec"))
        notebook.uses = uses("Grec")
        assertEquals(1, notebook.count("Grec"))
    }

    @Test
    fun `rows with a foreign id do not make duplicates and can be removed`() {
        val notebook = Notebook(rows = listOf(CuisineRow("x", "grec", false), CuisineRow("y", "", false)))
        assertEquals(1, notebook.names.count { Cuisines.key(it) == "grec" })
        notebook.apply(Cuisines.remove(notebook.rows, notebook.uses, "Grec"))
        assertTrue(notebook.names.none { Cuisines.key(it) == "grec" || it.isEmpty() })
    }

    @Test
    fun `several restaurants take a type at once, in the spelling of the list`() {
        val current = mapOf("r1" to "", "r2" to "japonais", "r3" to "Japonais", "r4" to "Thaï")
        val change = Cuisines.assign(emptyList(), current, " JAPONAIS ", keepExisting = false)!!
        assertEquals(mapOf("r1" to "Japonais", "r2" to "Japonais", "r4" to "Japonais"), change.restaurants)
        assertTrue(change.added.isEmpty())
        assertTrue(change.removed.isEmpty())
        assertEquals(1, Cuisines.replaced(current, "japonais"))
        assertEquals(0, Cuisines.replaced(mapOf("r1" to "", "r2" to "JAPONAIS"), "Japonais"))
    }

    @Test
    fun `a type already filled is kept when asked, never replaced silently`() {
        val current = mapOf("r1" to "", "r2" to "Thaï", "r3" to "")
        val change = Cuisines.assign(emptyList(), current, "Japonais", keepExisting = true)!!
        assertEquals(mapOf("r1" to "Japonais", "r3" to "Japonais"), change.restaurants)
        assertTrue(Cuisines.assign(emptyList(), mapOf("r2" to "Thaï"), "Japonais", keepExisting = true)!!.isEmpty)
    }

    @Test
    fun `a new type is added to the list once, and an empty name clears the type`() {
        val change = Cuisines.assign(emptyList(), mapOf("r1" to "", "r2" to ""), "Péruvien", keepExisting = false)!!
        assertEquals(listOf(CuisineRow(Cuisines.idFor("Péruvien"), "Péruvien", deleted = false)), change.added)
        assertEquals(2, change.restaurants.size)
        val cleared = Cuisines.assign(emptyList(), mapOf("r1" to "Thaï", "r2" to ""), "  ", keepExisting = false)!!
        assertEquals(mapOf("r1" to ""), cleared.restaurants)
        assertTrue(cleared.added.isEmpty())
        assertNull(Cuisines.assign(emptyList(), mapOf("r1" to ""), "x".repeat(Cuisines.MAX_LENGTH + 1), keepExisting = false))
    }

    @Test
    fun `searching ignores accents and case`() {
        val list = Notebook().list
        assertEquals(listOf("Coréen"), Cuisines.search(list, "COREE").map { it.name })
        assertEquals(list, Cuisines.search(list, " "))
    }
}
