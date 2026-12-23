package app.ajimi.domain.journal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HlcTest {

    @Test
    fun `encoded form sorts like the clock`() {
        val a = Hlc(1_000, 5, "a")
        val b = Hlc(1_000, 12, "a")
        val c = Hlc(2_000, 0, "a")
        assertTrue(a < b && b < c)
        assertTrue(a.encode() < b.encode() && b.encode() < c.encode())
        assertEquals(a, Hlc.parse(a.encode()))
    }

    @Test
    fun `malformed text is not a clock`() {
        assertNull(Hlc.parse("12-3-a"))
        assertNull(Hlc.parse("000000000001000-00001-a/b"))
    }

    @Test
    fun `now keeps increasing even when the phone clock goes back`() {
        var wall = 5_000L
        val clock = HlcClock("a", { wall })
        val first = clock.now()
        wall = 4_000L
        val second = clock.now()
        val third = clock.now()
        assertTrue(first < second && second < third)
    }

    @Test
    fun `a clock left far in the future starts again from the real time`() {
        val year = 365 * 24 * 60 * 60 * 1000L
        var wall = 1_000L + year
        val clock = HlcClock("a", { wall })
        clock.now()
        wall = 1_000
        assertEquals(Hlc(1_000, 0, "a"), clock.now())
        assertEquals(Hlc(1_000, 1, "a"), clock.now())
        val restarted = HlcClock("a", { wall }, initial = Hlc(wall + year, 3, "a"))
        assertTrue(restarted.receive(Hlc(2_000, 0, "b")))
        assertEquals(Hlc(2_000, 2, "a"), restarted.now())
    }

    @Test
    fun `receiving a remote change moves the clock past it`() {
        val clock = HlcClock("a", { 1_000L })
        val remote = Hlc(9_000, 3, "b")
        assertTrue(clock.receive(remote))
        assertTrue(clock.now() > remote)
    }

    @Test
    fun `a change from far in the future is refused`() {
        val clock = HlcClock("a", { 1_000L }, maxDriftMillis = 10_000)
        assertFalse(clock.receive(Hlc(1_000_000, 0, "b")))
        assertTrue(clock.now().wallMillis == 1_000L)
    }

    @Test
    fun `a full counter moves to the next millisecond instead of throwing`() {
        val clock = HlcClock("a", { 1_000L }, initial = Hlc(1_000, Hlc.MAX_COUNTER, "a"))
        assertEquals(Hlc(1_001, 0, "a"), clock.now())
        assertTrue(clock.now() > Hlc(1_001, 0, "a"))
    }

    @Test
    fun `a remote counter at the maximum is refused, one below moves the clock without breaking it`() {
        val clock = HlcClock("a", { 1_000L })
        assertFalse(clock.receive(Hlc(2_000, Hlc.MAX_COUNTER, "b")))
        assertEquals(1_000L, clock.now().wallMillis)

        val almost = Hlc(2_000, Hlc.MAX_COUNTER - 1, "b")
        assertTrue(clock.receive(almost))
        assertEquals(Hlc(2_001, 0, "a"), clock.now())
        assertTrue(clock.now() > almost)
    }
}
