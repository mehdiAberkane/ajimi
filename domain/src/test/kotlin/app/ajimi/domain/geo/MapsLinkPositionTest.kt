package app.ajimi.domain.geo

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapsLinkPositionTest {
    private fun near(expected: LatLng, actual: LatLng?, km: Double) {
        actual!!
        val d = Distance.km(expected, actual)
        assertTrue(d < km, "$actual est à $d km de $expected")
    }

    @Test
    fun `well known s2 cells fall where they should`() {
        // Cases S2 publiques bien connues : « 89c25 » couvre New York, « 47e66 » Paris.
        near(LatLng(40.7, -74.0), MapsLinkPosition.cellCenter(0x89c2500000000000uL.toLong()), 60.0)
        near(LatLng(48.86, 2.35), MapsLinkPosition.cellCenter(0x47e6600000000000uL.toLong()), 30.0)
    }

    @Test
    fun `a saved place link gives an approximate position`() {
        val paris = MapsLinkPosition.of(
            "https://www.google.com/maps/place/Chez+Invente/data=!4m2!3m1!1s0x47e66e2964e34e2d:0x8ddca9ee380ef7e0",
        )
        near(LatLng(48.86, 2.35), paris, 15.0)
    }

    @Test
    fun `links without a feature id give nothing`() {
        assertNull(MapsLinkPosition.of("https://maps.google.com/?cid=123"))
        assertNull(MapsLinkPosition.of("https://maps.app.goo.gl/abc"))
        assertNull(MapsLinkPosition.of(""))
        assertNull(MapsLinkPosition.cellCenter(0))
        assertNull(MapsLinkPosition.cellCenter(0xC000000000000001uL.toLong()))
        assertTrue(abs(MapsLinkPosition.cellCenter(0x1000000000000000)!!.latitude) <= 90)
    }
}
