package app.ajimi.ui.map

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Une épingle se touche à quelques millimètres près (AJI-135). */
class MapMemoryTest {
    private val pins = listOf(PinOnScreen("loin", 500f, 500f), PinOnScreen("a", 100f, 100f), PinOnScreen("b", 130f, 100f))

    @Test
    fun `a tap near a pin finds it, and the nearest of two`() {
        assertEquals("a", nearestPin(pins, 60f, 80f, reach = 48f))
        assertEquals("a", nearestPin(pins, 110f, 100f, reach = 48f))
        assertEquals("b", nearestPin(pins, 120f, 100f, reach = 48f))
    }

    @Test
    fun `a tap far from every pin finds nothing`() {
        assertNull(nearestPin(pins, 100f, 160f, reach = 48f))
        assertNull(nearestPin(emptyList(), 100f, 100f, reach = 48f))
    }

    @Test
    fun `pins of the same address come together, the others stay out`() {
        val door = listOf(PinOnScreen("a", 100f, 100f), PinOnScreen("b", 104f, 103f), PinOnScreen("c", 130f, 100f))
        assertEquals(listOf("a", "b"), stackedPins(door, "b", reach = 16f))
        assertEquals(listOf("c"), stackedPins(door, "c", reach = 16f))
        assertEquals(emptyList(), stackedPins(door, "partie", reach = 16f))
    }
}
