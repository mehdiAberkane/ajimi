package app.ajimi.domain.geo

/** Une position en degrés. */
data class LatLng(val latitude: Double, val longitude: Double) {
    /**
     * La seule règle du dépôt (AJI-145) : dans les limites du globe, et pas (0, 0), au large de l'Afrique, qui est une
     * valeur par défaut et non un resto.
     */
    fun isUsable(): Boolean = latitude in LATITUDES && longitude in LONGITUDES && !(latitude == 0.0 && longitude == 0.0)

    companion object {
        val LATITUDES = -90.0..90.0
        val LONGITUDES = -180.0..180.0

        /** La position, ou `null` si elle est incomplète ou inutilisable. */
        fun of(latitude: Double?, longitude: Double?): LatLng? =
            if (latitude == null || longitude == null) null else LatLng(latitude, longitude).takeIf(LatLng::isUsable)
    }
}

/** Où placer un resto : [approximate] si la position vient de son lien Google Maps, faute de vraie position. */
data class PlacePosition(val at: LatLng, val approximate: Boolean) {
    companion object {
        /** Sa vraie position, sinon celle de son lien ; `null` si on ne sait pas le placer. */
        fun of(latitude: Double?, longitude: Double?, sourceUrl: String): PlacePosition? =
            LatLng.of(latitude, longitude)?.let { PlacePosition(it, approximate = false) }
                ?: MapsLinkPosition.of(sourceUrl)?.takeIf(LatLng::isUsable)?.let { PlacePosition(it, approximate = true) }
    }
}
