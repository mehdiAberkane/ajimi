package app.ajimi.domain.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/** Distances sur quelques dizaines de kilomètres : la Terre y est assez plate pour un plan local. */
internal object Geo {
    const val KM_PER_DEGREE = 6371.0088 * PI / 180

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

    /** Points de trace par morceau : chaque morceau a sa boîte englobante, pour écarter d'un coup ce qui est loin. */
    private const val CHUNK = 64

    /** Un morceau de trace (ses points se suivent) et sa boîte englobante. */
    private class Chunk(val points: List<TrackPoint>) {
        val south = points.minOf { it.latitude }
        val north = points.maxOf { it.latitude }
        val west = points.minOf { it.longitude }
        val east = points.maxOf { it.longitude }

        /**
         * Au moins la distance de [p] à n'importe quel segment du morceau, dans la même mesure que
         * [Geo.distanceToSegmentKm] avec [scale] : la boîte contient tous les segments.
         */
        fun lowerBoundKm(p: TrackPoint, scale: Double): Double {
            val dy = maxOf(0.0, south - p.latitude, p.latitude - north) * Geo.KM_PER_DEGREE
            // Comme eastKm, par le plus court côté : une trace qui passe l'antiméridien n'est pas écartée à tort.
            val dLon = when {
                east - west > 180 -> 0.0
                p.longitude in west..east -> 0.0
                else -> minOf(degreesBetween(p.longitude, west), degreesBetween(p.longitude, east))
            }
            return hypot(dLon * Geo.KM_PER_DEGREE * scale, dy)
        }
    }

    private fun degreesBetween(a: Double, b: Double): Double = abs(((b - a) % 360 + 540) % 360 - 180)

    /** Les morceaux d'un tronçon ; deux morceaux voisins partagent un point, pour ne perdre aucun segment. */
    private fun chunks(segment: List<TrackPoint>): List<Chunk> = if (segment.size < 2) {
        emptyList()
    } else {
        (0 until segment.size - 1 step CHUNK).map { start -> Chunk(segment.subList(start, minOf(start + CHUNK, segment.size - 1) + 1)) }
    }

    /**
     * Chaque resto avec sa distance au tracé, du plus proche au plus éloigné, jusqu'à [maxKm] ; ni fermé ni en travaux.
     * Les morceaux de trace trop loin pour faire mieux sont écartés par leur boîte (AJI-95) : même résultat, sans
     * comparer chaque resto à chaque point.
     */
    fun nearby(track: GpxTrack, pins: List<Pin>, maxKm: Double): List<NearbyPin> {
        val chunks = track.segments.flatMap(::chunks)
        return pins.filter { it.available }.mapNotNull { pin ->
            val place = TrackPoint(pin.latitude, pin.longitude)
            val scale = Geo.scaleAt(place)
            var best = Double.MAX_VALUE
            for (chunk in chunks) {
                val bound = chunk.lowerBoundKm(place, scale)
                if (bound > maxKm || bound >= best) continue
                for (i in 1 until chunk.points.size) {
                    best = minOf(best, Geo.distanceToSegmentKm(place, chunk.points[i - 1], chunk.points[i], scale))
                }
            }
            if (best <= maxKm) NearbyPin(pin, best) else null
        }.sortedWith(compareBy({ it.distanceKm }, { it.pin.name }))
    }
}
