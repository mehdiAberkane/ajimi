package app.ajimi.domain.geo

/**
 * Un resto à placer : sa vraie position si on l'a, sinon celle de son lien Google Maps (approximative).
 * @param latitude `null` sans position saisie ou trouvée par l'adresse.
 */
data class NearbyCandidate(val id: String, val latitude: Double?, val longitude: Double?, val sourceUrl: String) {
    /** La position retenue, et si elle n'est qu'approximative. */
    fun position(): Pair<LatLng, Boolean>? {
        if (latitude != null && longitude != null && latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            !(latitude == 0.0 && longitude == 0.0)
        ) {
            return LatLng(latitude, longitude) to false
        }
        return MapsLinkPosition.of(sourceUrl)?.let { it to true }
    }
}

/** Un resto proche : [approximate] si sa position vient du lien. */
data class NearbyResult(val id: String, val distanceKm: Double, val approximate: Boolean)

/** Ce qu'il y a autour : les restos dans le rayon, du plus proche au plus loin, et ceux qu'on ne sait pas placer. */
data class NearbyList(val results: List<NearbyResult>, val withoutPosition: Int)

/** « Autour de moi » (AJI-15). */
object Nearby {
    /** Les rayons proposés, en kilomètres. */
    val RADII_KM = listOf(1, 2, 5, 10, 20)
    const val DEFAULT_RADIUS_KM = 2

    fun around(here: LatLng, candidates: List<NearbyCandidate>, radiusKm: Int): NearbyList {
        var withoutPosition = 0
        val results = candidates.mapNotNull { candidate ->
            val (position, approximate) = candidate.position() ?: run {
                withoutPosition++
                return@mapNotNull null
            }
            NearbyResult(candidate.id, Distance.km(here, position), approximate).takeIf { it.distanceKm <= radiusKm }
        }.sortedWith(compareBy<NearbyResult> { it.distanceKm }.thenBy { it.id })
        return NearbyList(results, withoutPosition)
    }

    /**
     * La distance à montrer : en mètres arrondis à 50 sous 1 km, en kilomètres à une décimale au-delà, entière
     * à partir de 10 km. Une position approximative est arrondie plus large, à 100 m.
     */
    fun label(distanceKm: Double, approximate: Boolean): String {
        val prefix = if (approximate) "≈ " else ""
        val meters = distanceKm * 1000
        return when {
            meters < 1000 -> {
                val step = if (approximate) 100 else 50
                val rounded = maxOf(step, (Math.round(meters / step) * step).toInt())
                if (rounded >= 1000) "${prefix}1 km" else "$prefix$rounded m"
            }
            distanceKm < 10 -> prefix + String.format(java.util.Locale.FRANCE, "%.1f km", distanceKm)
            else -> "$prefix${Math.round(distanceKm)} km"
        }
    }
}
