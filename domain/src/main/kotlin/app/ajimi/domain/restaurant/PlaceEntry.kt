package app.ajimi.domain.restaurant

/** Ce que l'on a donné dans « Depuis Google Maps » (AJI-171) : un lien, un identifiant Google, ou un nom à chercher. */
sealed interface PlaceEntry {
    /** Un lien, ou le texte entier d'un partage. */
    data class Link(val place: SharedPlace) : PlaceEntry

    /** @param placeId un Place ID de Google. */
    data class Id(val placeId: String) : PlaceEntry
    data class Search(val query: String) : PlaceEntry
    data object Empty : PlaceEntry

    companion object {
        const val MAX = 5000
        private const val ID_MIN = 20
        private const val PREFIX = "place_id:"

        fun read(text: String): PlaceEntry {
            val clean = text.take(MAX).trim()
            val id = clean.removePrefix(PREFIX).trim()
            if (looksLikeId(id) || (clean.startsWith(PREFIX) && GooglePlace.isId(id))) return Id(id)
            val shared = SharedLink.parse(clean)
            return when {
                shared.url.isNotEmpty() -> Link(shared)
                RestaurantForm.line(clean).isEmpty() -> Empty
                else -> Search(RestaurantForm.line(clean))
            }
        }

        /** Un Place ID mêle majuscules, minuscules et chiffres sans espace : un nom de resto collé n'en est pas un. */
        private fun looksLikeId(text: String): Boolean = GooglePlace.isId(text) && text.length >= ID_MIN &&
            (text.startsWith("ChIJ") || (text.any(Char::isDigit) && text.any(Char::isUpperCase) && text.any(Char::isLowerCase)))
    }
}
