package app.ajimi.domain.map

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/** Distances sur quelques dizaines de kilomètres : la Terre y est assez plate pour un plan local. */
internal object Geo {
    private const val KM_PER_DEGREE = 6371.0088 * PI / 180

    fun distanceKm(a: TrackPoint, b: TrackPoint): Double = hypot(
        eastKm(a, b, cos(Math.toRadians((a.latitude + b.latitude) / 2))),
        (b.latitude - a.latitude) * KM_PER_DEGREE,
    )

    /** Ce que vaut un degré de longitude à la latitude de [p], par rapport à un degré de latitude. */
    fun scaleAt(p: TrackPoint): Double = cos(Math.toRadians(p.latitude))

    /** Distance de [p] au segment [a]–[b]. [scale] : [scaleAt] de p, à calculer une fois pour toute une trace. */
    fun distanceToSegmentKm(p: TrackPoint, a: TrackPoint, b: TrackPoint, scale: Double = scaleAt(p)): Double {
        val ax = eastKm(p, a, scale)
        val ay = (a.latitude - p.latitude) * KM_PER_DEGREE
        val dx = eastKm(a, b, scale)
        val dy = (b.latitude - a.latitude) * KM_PER_DEGREE
        val length2 = dx * dx + dy * dy
        val t = if (length2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / length2).coerceIn(0.0, 1.0)
        return hypot(ax + t * dx, ay + t * dy)
    }

    /** L'écart vers l'est, par le plus court (une trace peut passer le méridien 180). */
    private fun eastKm(from: TrackPoint, to: TrackPoint, scale: Double): Double {
        val degrees = to.longitude - from.longitude
        val short = if (degrees > 180) {
            degrees - 360
        } else if (degrees < -180) {
            degrees + 360
        } else {
            degrees
        }
        return short * scale * KM_PER_DEGREE
    }
}

/** Un resto et sa distance au tracé, à vol d'oiseau. */
data class NearbyPin(val pin: Pin, val distanceKm: Double)

/** Les restos du carnet le long d'une trace (AJI-59). */
object RoadTrip {
    val RADII_KM = listOf(2, 5, 10, 20)
    const val DEFAULT_RADIUS_KM = 5

    /** Chaque resto avec sa distance au tracé, du plus proche au plus éloigné, jusqu'à [maxKm] ; ni fermé ni en travaux. */
    fun nearby(track: GpxTrack, pins: List<Pin>, maxKm: Double): List<NearbyPin> = pins.filter { it.available }.mapNotNull { pin ->
        val place = TrackPoint(pin.latitude, pin.longitude)
        val scale = Geo.scaleAt(place)
        val distance = track.segments.minOf { segment ->
            var best = Double.MAX_VALUE
            for (i in 1 until segment.size) {
                best = minOf(best, Geo.distanceToSegmentKm(place, segment[i - 1], segment[i], scale))
            }
            best
        }
        if (distance <= maxKm) NearbyPin(pin, distance) else null
    }.sortedWith(compareBy({ it.distanceKm }, { it.pin.name }))
}
