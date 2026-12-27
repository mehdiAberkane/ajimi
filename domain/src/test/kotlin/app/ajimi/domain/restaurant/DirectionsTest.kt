package app.ajimi.domain.restaurant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DirectionsTest {
    private val maps = "https://maps.app.goo.gl/abc123"

    @Test
    fun `the position first, then the address, then the maps link`() {
        assertEquals("geo:45.75,4.85?q=45.75,4.85(Chez%20L%C3%A9a%20bis)", Directions.uri("Chez Léa (bis)", "1 rue X", 45.75, 4.85, maps))
        assertEquals("geo:0,0?q=1%20rue%20X%20%26%20Y", Directions.uri("Chez Léa", " 1 rue X & Y ", null, 4.85, maps))
        assertEquals(maps, Directions.uri("Chez Léa", " ", null, null, maps))
    }

    @Test
    fun `nothing to open when the place is unknown or the link is not a map`() {
        assertNull(Directions.uri("Chez Léa", "", null, null, ""))
        assertNull(Directions.uri("Chez Léa", "", 200.0, 4.0, "https://exemple.fr"))
        assertNull(Directions.uri("Chez Léa", "", null, null, "javascript:alert(1)"))
    }
}
