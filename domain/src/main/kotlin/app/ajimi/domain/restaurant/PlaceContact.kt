package app.ajimi.domain.restaurant

/**
 * L'état du lieu, noté à la main. [wire] est sa valeur dans le journal : elle ne doit jamais changer.
 * Une valeur inconnue, écrite par une version plus récente, compte comme ouvert.
 */
enum class PlaceStatus(val wire: String) {
    OPEN(""),
    WORKS("works"),
    CLOSED("closed"),
    ;

    /** Peut être proposé : « Ce soir ? », widget, rappels, virées. */
    val isAvailable: Boolean get() = this == OPEN

    companion object {
        const val WIRE_MAX = 20
        fun of(wire: String): PlaceStatus = entries.firstOrNull { it.wire == wire } ?: OPEN
    }
}

/** Un numéro de téléphone, gardé comme il a été écrit. */
object PhoneNumber {
    const val MAX_LENGTH = 30
    private val pattern = Regex("""^\+?[0-9 .()/\-]+$""")
    private val digits = 3..15

    /**
     * Ce que le clavier d'appel doit composer, ou `null` si ce n'est pas un numéro.
     * Les codes de service (`*`, `#`) sont refusés : une fiche reçue ne doit pas pouvoir en glisser un.
     */
    fun dial(text: String): String? {
        val clean = text.trim()
        if (clean.length > MAX_LENGTH || !pattern.matches(clean)) return null
        // « +33 (0)1 23… » : le zéro entre parenthèses ne se compose pas avec l'indicatif du pays.
        val international = clean.startsWith("+")
        val number = (if (international) clean.replace("(0)", "") else clean).filter { it in '0'..'9' }
        return number.takeIf { it.length in digits }?.let { if (international) "+$it" else it }
    }

    /** Le premier numéro valable d'une liste « +33 1 …; +33 6 … », comme dans OpenStreetMap. */
    fun first(text: String): String = text.split(';', ',').map(String::trim).firstOrNull { dial(it) != null }.orEmpty()
}
