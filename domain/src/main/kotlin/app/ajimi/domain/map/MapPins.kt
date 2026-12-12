package app.ajimi.domain.map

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
)

/** Le rectangle qui contient toutes les épingles. */
data class Bounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    val isPoint: Boolean get() = south == north && west == east
}

data class MapPins(val pins: List<Pin>, val withoutPosition: Int) {
    val bounds: Bounds? = pins.takeIf { it.isNotEmpty() }?.let { list ->
        Bounds(
            south = list.minOf { it.latitude },
            west = list.minOf { it.longitude },
            north = list.maxOf { it.latitude },
            east = list.maxOf { it.longitude },
        )
    }

    companion object {
        const val LOVED_AVERAGE = 7.0

        fun of(places: List<MapPlace>): MapPins {
            val (located, missing) = places.partition { hasPosition(it.latitude, it.longitude) }
            val pins = located.map {
                Pin(it.id, it.name, it.latitude!!, it.longitude!!, kind(it.visitCount, it.average), it.tags, it.available)
            }
            return MapPins(pins, missing.size)
        }

        fun kind(visitCount: Int, average: Double?): PinKind = when {
            visitCount == 0 -> PinKind.TO_TRY
            average != null && average >= LOVED_AVERAGE -> PinKind.LOVED
            else -> PinKind.TRIED
        }

        /** Une position utilisable ; (0, 0), au large de l'Afrique, est une valeur par défaut, pas un resto. */
        fun hasPosition(latitude: Double?, longitude: Double?): Boolean =
            latitude != null && longitude != null &&
                latitude.isFinite() && longitude.isFinite() &&
                latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
                !(latitude == 0.0 && longitude == 0.0)
    }
}
