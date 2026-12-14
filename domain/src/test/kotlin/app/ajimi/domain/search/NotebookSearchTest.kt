package app.ajimi.domain.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotebookSearchTest {
    private val search = NotebookSearch.index(
        mapOf(
            "dish" to listOf(SearchField.NAME to "Kintaro", SearchField.DISH to "Ramen au porc", SearchField.CUISINE to "Japonais"),
            "comment" to listOf(
                SearchField.NAME to "Bofinger",
                SearchField.VISIT_COMMENT to "Très bon accueil mais on a surtout regretté les ramen d'en face, à retenter un jour",
            ),
            "name" to listOf(SearchField.NAME to "Le Bon Ramen", SearchField.DISH to "Gyoza"),
            "first" to listOf(SearchField.NAME to "Ramen Ya"),
            "other" to listOf(
                SearchField.NAME to "Chez Zoé",
                SearchField.NOTE to "Bœuf carottes",
                SearchField.RECOMMENDED_BY to "Élodie",
                SearchField.DISTRICT to "Bastille",
                SearchField.TAGS to "",
            ),
        ),
    )

    private fun ids(query: String) = search.find(query).map { it.restaurantId }

    @Test
    fun `names come first, then dishes and comments`() {
        assertEquals(listOf("first", "name", "comment", "dish"), ids("ramen"))
        assertEquals(listOf("first", "name", "comment", "dish"), ids("  RÂMEN "))
    }

    @Test
    fun `accents, ligatures and curly apostrophes do not matter`() {
        assertEquals(listOf("other"), ids("boeuf"))
        assertEquals(listOf("other"), ids("bœuf"))
        assertEquals(listOf("other"), ids("zoe"))
        assertEquals(listOf("comment"), ids("d’en"))
    }

    @Test
    fun `every word is needed, in any field`() {
        assertEquals(listOf("dish"), ids("ramen japonais"))
        assertEquals(listOf("other"), ids("elodie bastille"))
        assertTrue(ids("ramen bastille").isEmpty())
    }

    @Test
    fun `a blank query finds nothing`() {
        assertTrue(ids("").isEmpty())
        assertTrue(ids("  \n ").isEmpty())
    }

    @Test
    fun `the excerpt shows what the row does not`() {
        val hits = search.find("ramen").associate { it.restaurantId to it.excerpt }
        assertNull(hits["first"])
        assertNull(hits["name"])
        assertEquals(SearchExcerpt(SearchField.DISH, "Ramen au porc"), hits["dish"])
        assertEquals(
            SearchExcerpt(SearchField.VISIT_COMMENT, "…a surtout regretté les ramen d'en face, à retenter un jour"),
            hits["comment"],
        )
        assertEquals(SearchField.RECOMMENDED_BY, search.find("elodie bastille").single().excerpt?.field)
        assertNull(search.find("bastille").single().excerpt)
    }

    @Test
    fun `a long excerpt is cut`() {
        val long = NotebookSearch.index(mapOf("a" to listOf(SearchField.NOTE to "ramen " + "x".repeat(500))))
        assertEquals(91, long.find("ramen").single().excerpt!!.text.length)
    }
}
