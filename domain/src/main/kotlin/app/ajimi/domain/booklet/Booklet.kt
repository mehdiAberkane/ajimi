package app.ajimi.domain.booklet

import app.ajimi.domain.visit.Score

/** Un plat du livret, avec la moyenne de ses notes. */
data class BookletDish(val name: String, val average: Double?)

/** Une visite : le jour, la note de chacun (prénom → note), les plats, et les empreintes des photos. */
data class BookletVisit(
    val epochDay: Long,
    val scores: List<Pair<String, Int>> = emptyList(),
    val dishes: List<BookletDish> = emptyList(),
    val photos: List<String> = emptyList(),
    /** L'année seule, quand le jour est inconnu (AJI-175). */
    val year: Int? = null,
)

data class BookletPlace(val name: String, val details: String, val address: String, val visits: List<BookletVisit>) {
    val average: Double? get() = Score.average(visits.flatMap { visit -> visit.scores.map { it.second } })
}

/** Le livret d'une liste ou d'une année (AJI-165). [photosLeftOut] : les photos du carnet qui n'y sont pas. */
data class Booklet(val title: String, val places: List<BookletPlace>, val photosLeftOut: Int = 0) {
    val visits: Int get() = places.sumOf { it.visits.size }
    val photos: Int get() = places.sumOf { place -> place.visits.sumOf { it.photos.size } }

    /**
     * Ne garde que les photos présentes sur ce téléphone, au plus [max] : une par resto, puis une deuxième, etc., pour
     * qu'aucun resto ne prenne toute la place.
     */
    fun withPhotos(max: Int, isHere: (String) -> Boolean): Booklet {
        val byPlace = places.map { place -> place.visits.flatMap { it.photos }.distinct().filter(isHere) }
        val turns = (0 until (byPlace.maxOfOrNull { it.size } ?: 0)).asSequence()
        val kept = turns.flatMap { turn -> byPlace.asSequence().mapNotNull { it.getOrNull(turn) } }.distinct().take(max).toSet()
        val trimmed = copy(
            places = places.map { place -> place.copy(visits = place.visits.map { it.copy(photos = it.photos.filter(kept::contains)) }) },
        )
        return trimmed.copy(photosLeftOut = photos - trimmed.photos)
    }

    companion object {
        /** Le PDF garde les photos sans perte (environ 0,5 Mo chacune) : au-delà, il ne passe plus dans un mail. */
        const val MAX_PHOTOS = 40
        private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

        /** Un nom de fichier que tout système accepte. */
        fun fileName(title: String): String = title.replace(forbidden, " ").trim().take(80).trim().ifEmpty { "Ajimi" } + ".pdf"
    }
}
