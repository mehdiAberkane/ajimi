package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GooglePlaceTest {
    @Test
    fun `only google maps and share links are sent to google`() {
        assertTrue(GooglePlace.canResolve("https://www.google.com/maps/place/Chez+Zo%C3%A9/data=!4m2"))
        assertTrue(GooglePlace.canResolve("https://maps.google.fr/?cid=123"))
        assertTrue(GooglePlace.canResolve("https://maps.app.goo.gl/AbC123"))
        assertFalse(GooglePlace.canResolve("http://maps.app.goo.gl/AbC123"))
        assertFalse(GooglePlace.canResolve("https://exemple.fr/maps/place/x"))
        assertFalse(GooglePlace.canResolve("https://maps.app.goo.gl.exemple.fr/x"))
        assertFalse(GooglePlace.canResolve("pas un lien"))
        assertFalse(GooglePlace.canResolve(""))
    }

    @Test
    fun `a place id keeps to safe characters`() {
        assertTrue(GooglePlace.isId("ChIJj61dQgK6j4AR4GeTYWZsKWw"))
        assertFalse(GooglePlace.isId("ChIJ/../../x"))
        assertFalse(GooglePlace.isId("court"))
        assertFalse(GooglePlace.isId("a".repeat(GooglePlace.ID_MAX + 1)))
    }

    @Test
    fun `the queue skips refused links and keeps its order`() {
        val links = listOf(
            PlaceLink("1", "https://maps.app.goo.gl/a"),
            PlaceLink("2", "https://exemple.fr"),
            PlaceLink("3", "https://maps.app.goo.gl/b"),
            PlaceLink("4", "https://maps.app.goo.gl/c"),
        )
        val pending = GooglePlace.pending(links, unresolved = setOf(links[2].memory), limit = 5)
        assertEquals(listOf("1", "4"), pending.map { it.restaurantId })
        assertEquals(listOf("1"), GooglePlace.pending(links, emptySet(), limit = 1).map { it.restaurantId })
        assertEquals("3 https://maps.app.goo.gl/b", links[2].memory)
    }
}
