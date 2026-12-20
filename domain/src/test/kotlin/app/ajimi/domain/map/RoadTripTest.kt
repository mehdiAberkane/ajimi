package app.ajimi.domain.map

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoadTripTest {
    private fun gpx(body: String) = """<?xml version="1.0"?><gpx version="1.1" creator="essai">$body</gpx>"""
    private fun pts(vararg points: Pair<Double, Double>) =
        points.joinToString("") { (lat, lon) -> """<trkpt lat="$lat" lon="$lon"><ele>12</ele></trkpt>""" }

    private fun pin(id: String, lat: Double, lon: Double) = Pin(id, id, lat, lon, PinKind.TO_TRY)

    @Test
    fun `the segments of a track are read apart`() {
        val track = GpxTrack.parse(
            gpx("<trk><trkseg>${pts(45.0 to 5.0, 45.1 to 5.0)}</trkseg><trkseg>${pts(46.0 to 5.0, 46.1 to 5.2)}</trkseg></trk>"),
        )
        assertNotNull(track)
        assertEquals(listOf(2, 2), track.segments.map { it.size })
        assertEquals(Bounds(45.0, 5.0, 46.1, 5.2), track.bounds)
    }

    @Test
    fun `attributes in any order, quotes and prefixes are read`() {
        val text = """<g:gpx><g:trk><g:trkseg><g:trkpt lon='5.0' lat='45.0'/><g:trkpt
            lon = "5.1" lat = "45.1" /></g:trkseg></g:trk></g:gpx>"""
        assertEquals(listOf(TrackPoint(45.0, 5.0), TrackPoint(45.1, 5.1)), GpxTrack.parse(text)?.segments?.single())
    }

    @Test
    fun `a planned route is used when there is no recorded track`() {
        val route = """<rte><rtept lat="45.0" lon="5.0"/><rtept lat="45.5" lon="5.0"/></rte>"""
        assertEquals(2, GpxTrack.parse(gpx(route))?.segments?.single()?.size)
        val both = GpxTrack.parse(gpx(route + "<trk><trkseg>${pts(10.0 to 5.0, 11.0 to 5.0)}</trkseg></trk>"))
        assertEquals(10.0, both?.bounds?.south)
    }

    @Test
    fun `impossible points and comments are skipped, repeated points thinned`() {
        val track = GpxTrack.parse(
            gpx(
                "<!-- ${pts(1.0 to 1.0)} --><trk><trkseg>" +
                    pts(45.0 to 5.0, 45.00001 to 5.0, 95.0 to 5.0, Double.NaN to 5.0, 45.1 to 5.0) + "</trkseg></trk>",
            ),
        )
        assertEquals(listOf(TrackPoint(45.0, 5.0), TrackPoint(45.1, 5.0)), track?.segments?.single())
    }

    @Test
    fun `what is not a usable GPX is refused`() {
        assertNull(GpxTrack.parse(""))
        assertNull(GpxTrack.parse("<kml>${pts(45.0 to 5.0, 46.0 to 5.0)}</kml>"))
        assertNull(GpxTrack.parse(gpx("<wpt lat=\"45\" lon=\"5\"/>")))
        assertNull(GpxTrack.parse(gpx("<trk><trkseg>${pts(45.0 to 5.0)}</trkseg></trk>")))
        assertNull(GpxTrack.parse(gpx("<trk><trkseg>" + "<trkpt lat=\"1\" lon=\"1\"/>".repeat(GpxTrack.MAX_TAGS) + "</trkseg></trk>")))
        assertNull(GpxTrack.parse(" ".repeat(GpxTrack.MAX_BYTES + 1)))
    }

    @Test
    fun `a file full of unclosed markup is read in one pass`() {
        val start = System.nanoTime()
        assertNull(GpxTrack.parse("<gpx>" + "<!--".repeat(1_000_000)))
        assertNull(GpxTrack.parse("<gpx>" + "<trkpt lat=".repeat(500_000)))
        assertNull(GpxTrack.parse("<" + "a".repeat(5_000_000)))
        assertTrue((System.nanoTime() - start) / 1_000_000_000 < 20)
    }

    @Test
    fun `restos near the track come closest first`() {
        val track = GpxTrack(listOf(listOf(TrackPoint(45.0, 5.0), TrackPoint(46.0, 5.0))))
        val found = RoadTrip.nearby(
            track,
            listOf(
                pin("loin", 45.5, 6.0),
                pin("4km", 45.5, 5.05),
                pin("dessus", 45.25, 5.0),
                pin("apres", 46.05, 5.0),
                pin("fermé", 45.3, 5.0).copy(available = false),
            ),
            maxKm = 10.0,
        )
        assertEquals(listOf("dessus", "4km", "apres"), found.map { it.pin.id })
        // Un degré de longitude à 45,5° : 111,2 km × cos(45,5°) ≈ 77,9 km.
        assertEquals(listOf(0.0, 3.9, 5.6), found.map { Math.round(it.distanceKm * 10) / 10.0 })
    }

    @Test
    fun `the gap between two segments is not part of the track`() {
        val track = GpxTrack(
            listOf(listOf(TrackPoint(45.0, 5.0), TrackPoint(45.1, 5.0)), listOf(TrackPoint(46.0, 5.0), TrackPoint(46.1, 5.0))),
        )
        assertEquals(emptyList(), RoadTrip.nearby(track, listOf(pin("trou", 45.5, 5.0)), maxKm = 20.0))
    }

    @Test
    fun `a track across the 180th meridian stays short`() {
        val track = GpxTrack(listOf(listOf(TrackPoint(-17.0, 179.9), TrackPoint(-17.0, -179.9))))
        val found = RoadTrip.nearby(track, listOf(pin("fidji", -17.0, 180.0), pin("ailleurs", -17.0, 0.0)), maxKm = 5.0)
        assertEquals(listOf("fidji"), found.map { it.pin.id })
    }
}

/** Écarter les morceaux de trace par leur boîte (AJI-95) ne change aucun résultat. */
class RoadTripPruningTest {
    private fun bruteForce(track: GpxTrack, pins: List<Pin>, maxKm: Double): List<NearbyPin> =
        pins.filter { it.available }.mapNotNull { pin ->
            val place = TrackPoint(pin.latitude, pin.longitude)
            val scale = Geo.scaleAt(place)
            val distance = track.segments.minOf { segment ->
                var best = Double.MAX_VALUE
                for (i in 1 until segment.size) best = minOf(best, Geo.distanceToSegmentKm(place, segment[i - 1], segment[i], scale))
                best
            }
            if (distance <= maxKm) NearbyPin(pin, distance) else null
        }.sortedWith(compareBy({ it.distanceKm }, { it.pin.name }))

    @Test
    fun `same result as comparing every pin to every point, also across the antimeridian`() {
        val random = kotlin.random.Random(42)
        for ((lat0, lon0) in listOf(45.0 to 5.0, -33.0 to 179.6, 64.0 to -20.0)) {
            var lat = lat0
            var lon = lon0
            val segments = List(3) {
                List(1 + random.nextInt(400)) {
                    lat += random.nextDouble(-0.01, 0.01)
                    lon = ((lon + random.nextDouble(-0.005, 0.02) + 540) % 360) - 180
                    TrackPoint(lat, lon)
                }
            }
            val track = GpxTrack(segments)
            val pins = List(300) { i ->
                val near = segments.flatten().random(random)
                val lonPin = ((near.longitude + random.nextDouble(-0.4, 0.4) + 540) % 360) - 180
                Pin("p$i", "Resto $i", near.latitude + random.nextDouble(-0.3, 0.3), lonPin, PinKind.TO_TRY, available = i % 17 != 0)
            }
            for (radius in RoadTrip.RADII_KM) {
                assertEquals(
                    bruteForce(track, pins, radius.toDouble()),
                    RoadTrip.nearby(track, pins, radius.toDouble()),
                    "$lat0,$lon0 $radius km",
                )
            }
        }
    }
}
