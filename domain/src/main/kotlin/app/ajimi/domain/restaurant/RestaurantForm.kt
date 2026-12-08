package app.ajimi.domain.restaurant

/** Ce que l'utilisateur a saisi dans la fiche d'un resto, tel quel. */
data class RestaurantDraft(
    val name: String = "",
    val address: String = "",
    val district: String = "",
    val cuisine: String = "",
    val priceLevel: Int? = null,
    val tags: String = "",
    val recommendedBy: String = "",
    val note: String = "",
)

/** Une fiche nettoyée et bornée, prête à être écrite dans le journal. */
data class RestaurantFields(
    val name: String,
    val address: String,
    val district: String,
    val cuisine: String,
    val priceLevel: Int?,
    val tags: List<String>,
    val recommendedBy: String,
    val note: String,
)

enum class RestaurantError { NAME_REQUIRED, TOO_LONG, INVALID_PRICE }

object RestaurantForm {
    const val NAME_MAX = 100
    const val ADDRESS_MAX = 200
    const val SHORT_MAX = 60
    const val NOTE_MAX = 2000
    const val PRICE_MIN = 1
    const val PRICE_MAX = 4

    sealed interface Result {
        data class Valid(val fields: RestaurantFields) : Result
        data class Invalid(val errors: Set<RestaurantError>) : Result
    }

    fun validate(draft: RestaurantDraft): Result {
        val errors = mutableSetOf<RestaurantError>()
        val name = line(draft.name)
        if (name.isEmpty()) errors += RestaurantError.NAME_REQUIRED
        val address = line(draft.address)
        val district = line(draft.district)
        val cuisine = line(draft.cuisine)
        val recommendedBy = line(draft.recommendedBy)
        val note = text(draft.note)
        if (name.length > NAME_MAX || address.length > ADDRESS_MAX || note.length > NOTE_MAX ||
            listOf(district, cuisine, recommendedBy).any { it.length > SHORT_MAX }
        ) {
            errors += RestaurantError.TOO_LONG
        }
        if (draft.priceLevel != null && draft.priceLevel !in PRICE_MIN..PRICE_MAX) errors += RestaurantError.INVALID_PRICE
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        return Result.Valid(
            RestaurantFields(name, address, district, cuisine, draft.priceLevel, Tags.parse(draft.tags), recommendedBy, note),
        )
    }

    /** Une ligne : sans caractères de contrôle, espaces regroupés. */
    internal fun line(raw: String): String =
        raw.replace(Regex("\\s+"), " ").filterNot(Char::isISOControl).trim()

    /** Un texte libre : les retours à la ligne restent, les autres caractères de contrôle partent. */
    internal fun text(raw: String): String =
        raw.replace("\r\n", "\n").filter { it == '\n' || !it.isISOControl() }.trim()
}

object Tags {
    const val MAX_COUNT = 20
    const val MAX_LENGTH = 30

    /** « Ramen, terrasse , ramen » → [Ramen, terrasse] : sans doublons (casse ignorée), bornés. */
    fun parse(text: String): List<String> =
        text.split(',', ';', '\n')
            .map(RestaurantForm::line)
            .filter { it.isNotEmpty() }
            .map { it.take(MAX_LENGTH).trim() }
            .distinctBy { it.lowercase() }
            .take(MAX_COUNT)

    fun format(tags: List<String>): String = tags.joinToString(", ")
}
