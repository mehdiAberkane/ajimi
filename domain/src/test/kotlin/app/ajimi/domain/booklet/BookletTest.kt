package app.ajimi.domain.booklet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BookletTest {
    private fun place(name: String, vararg photos: String) =
        BookletPlace(name, "", "", listOf(BookletVisit(20_000, photos = photos.toList())))

    @Test
    fun `every place gets a photo before any gets a second one`() {
        val booklet = Booklet("Tokyo", listOf(place("A", "a1", "a2", "a3"), place("B", "b1", "b2"), place("C"))).withPhotos(3) { true }
        assertEquals(listOf(listOf("a1", "a2"), listOf("b1"), emptyList()), booklet.places.map { it.visits.single().photos })
        assertEquals(3 to 2, booklet.photos to booklet.photosLeftOut)
    }

    @Test
    fun `photos not yet on this phone are left out and counted`() {
        val booklet = Booklet("Tokyo", listOf(place("A", "a1", "a2"))).withPhotos(60) { it == "a2" }
        assertEquals(listOf("a2"), booklet.places.single().visits.single().photos)
        assertEquals(1, booklet.photosLeftOut)
        assertEquals(0, Booklet("Vide", emptyList()).withPhotos(60) { true }.photosLeftOut)
    }

    @Test
    fun `the average is that of the visits shown`() {
        val visits = listOf(BookletVisit(1, listOf("Alex" to 8, "Sam" to 6)), BookletVisit(2, listOf("Alex" to 10)))
        assertEquals(8.0, BookletPlace("A", "", "", visits).average)
        assertNull(place("A").average)
    }

    @Test
    fun `the file name is accepted everywhere`() {
        assertEquals("Tokyo 2027.pdf", Booklet.fileName("Tokyo 2027"))
        assertEquals("Été a b.pdf", Booklet.fileName("Été a/b?"))
        assertEquals("Ajimi.pdf", Booklet.fileName("///"))
    }
}
