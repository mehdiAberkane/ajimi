package app.ajimi.domain.map

import app.ajimi.domain.geo.MapsLinkPosition
import kotlin.math.floor

/** Ce que la carte sait d'un resto. */
data class MapPlace(
    val id: String,
    val name: String,
    val latitude: Double?,
    val longitude: Double?,
    val visitCount: Int,
    /** Moyenne sur 10 des visites, `null` sans note. */
    val average: Double?,
    val tags: List<String> = emptyList(),
    /** Ni fermé, ni en travaux. */
    val available: Boolean = true,
    /** Le lien Google Maps d'où le resto a été importé : il donne une position approximative (AJI-109). */
    val sourceUrl: String = "",
)

enum class PinKind {
    /** Pas encore de visite. */
    TO_TRY,

    /** Visité. */
    TRIED,

    /** Visité et aimé : moyenne d'au moins [MapPins.LOVED_AVERAGE]. */
    LOVED,
}

data class Pin(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val kind: PinKind,
    val tags: List<String> = emptyList(),
    val available: Boolean = true,
    /** Placée à la position lue dans le lien Google Maps, faute de vraie position (AJI-109). */
    val approximate: Boolean = false,
)

/** Un rectangle de la carte. */
data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    val isPoint: Boolean get() = south == north && west == east

    companion object {
        /** Le rectangle qui contient toutes ces épingles ; `null` s'il n'y en a pas. */
        fun of(pins: List<Pin>): Bounds? = if (pins.isEmpty()) {
            null
        } else {
            Bounds(
                south = pins.minOf { it.latitude },
                west = pins.minOf { it.longitude },
                north = pins.maxOf { it.latitude },
                east = pins.maxOf { it.longitude },
            )
        }
    }
}

data class MapPins(val pins: List<Pin>, val withoutPosition: Int) {
    /**
     * La zone où il y a le plus de restos, pour ouvrir la carte sans connaître la position (AJI-65). Cadrer
     * tout le carnet ne marche pas : avec un seul resto à La Réunion, la carte s'ouvrait sur l'Afrique.
     */
    val mainZone: Bounds? = mainZone(pins)

    companion object {
        const val LOVED_AVERAGE = 7.0

        /** Une ville et ses environs, une région, un pays. */
        private val ZONES_KM = listOf(50, 200, 800)
        private const val CELLS_PER_DEGREE = 10

        /** La plus petite zone qui réunit au moins la moitié des restos ; à défaut, la plus fournie des grandes. */
        private fun mainZone(pins: List<Pin>): Bounds? {
            if (pins.isEmpty()) return null
            // Les restos voisins sont comptés ensemble : comparer chaque paire serait long sur un gros carnet.
            val cells = pins.groupBy { floor(it.latitude * CELLS_PER_DEGREE) to floor(it.longitude * CELLS_PER_DEGREE) }
                .values.map { TrackPoint(it.first().latitude, it.first().longitude) to it }
            var zone = emptyList<Pin>()
            for (km in ZONES_KM) {
                val center = cells.maxBy { (from, _) ->
                    cells.sumOf { (to, near) ->
                        if (Geo.distanceKm(from, to) <=
                            km
                        ) {
                            near.size
                        } else {
                            0
                        }
                    }
                }.first
                zone = cells.filter { (to, _) -> Geo.distanceKm(center, to) <= km }.flatMap { it.second }
                if (zone.size * 2 >= pins.size) break
            }
            return Bounds.of(zone)
        }

        /**
         * Chaque resto à sa vraie position ; sans elle, à celle de son lien Google Maps, marquée approximative. Calculée
         * à chaque fois, jamais enregistrée ni synchronisée (AJI-109, comme AJI-15).
         */
        fun of(places: List<MapPlace>): MapPins {
            var missing = 0
            val pins = places.mapNotNull { place ->
                val (position, approximate) = position(place.latitude, place.longitude, place.sourceUrl) ?: run {
                    missing++
                    return@mapNotNull null
                }
                Pin(
                    place.id,
                    place.name,
                    position.first,
                    position.second,
                    kind(place.visitCount, place.average),
                    place.tags,
                    place.available,
                    approximate,
                )
            }
            return MapPins(pins, missing)
        }

        /** La position retenue (latitude, longitude), et si elle n'est qu'approximative ; `null` si on ne sait pas placer le resto. */
        fun position(latitude: Double?, longitude: Double?, sourceUrl: String): Pair<Pair<Double, Double>, Boolean>? {
            if (hasPosition(latitude, longitude)) return (latitude!! to longitude!!) to false
            if (sourceUrl.isEmpty()) return null
            val link = MapsLinkPosition.of(sourceUrl) ?: return null
            return (link.latitude to link.longitude).takeIf { hasPosition(it.first, it.second) }?.let { it to true }
        }

        fun kind(visitCount: Int, average: Double?): PinKind = when {
            visitCount == 0 -> PinKind.TO_TRY
            average != null && average >= LOVED_AVERAGE -> PinKind.LOVED
            else -> PinKind.TRIED
        }

        /** Une position utilisable ; (0, 0), au large de l'Afrique, est une valeur par défaut, pas un resto. */
        fun hasPosition(latitude: Double?, longitude: Double?): Boolean = latitude != null && longitude != null &&
            latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            !(latitude == 0.0 && longitude == 0.0)
    }
}
