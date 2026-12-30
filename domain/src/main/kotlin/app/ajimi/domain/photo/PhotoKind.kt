package app.ajimi.domain.photo

/** Ce que montre une photo rangée sur la fiche d'un resto (AJI-160). [wire] est écrit dans le carnet et ne change jamais. */
enum class PhotoKind(val wire: String) {
    /** La devanture ou la salle : c'est elle qui illustre le resto dans les listes. */
    PLACE("place"),
    MENU("menu"),
    DISH("dish"),
    ;

    companion object {
        const val WIRE_MAX = 20

        /** `null` pour une photo de visite, ou un genre d'une version plus récente. */
        fun of(wire: String): PhotoKind? = entries.firstOrNull { it.wire == wire }
    }
}
