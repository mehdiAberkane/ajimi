package app.ajimi.domain.visit

import app.ajimi.domain.restaurant.RestaurantForm

/** Une note de membre : de 1 à 10, saisie d'un appui. */
object Score {
    const val MIN = 1
    const val MAX = 10
    val range = MIN..MAX
    fun isValid(score: Int) = score in range

    /** La moyenne des notes valides, ou `null` s'il n'y en a pas. */
    fun average(scores: Collection<Int>): Double? = scores.filter(::isValid).takeIf { it.isNotEmpty() }?.average()
}

/** Montants en centimes : jamais de virgule flottante pour de l'argent. */
object Money {
    const val MAX_CENTS = 100_000_00L
    private val pattern = Regex("^(\\d{1,6})(?:[.,](\\d{1,2}))?$")

    /**
     * « 23 », « 23,5 », « 23.50 € » → centimes. Vide → `Parsed(null)`.
     * @return `null` si le texte n'est pas un montant raisonnable.
     */
    fun parse(text: String): Parsed? {
        val clean = text.replace("€", "").replace(Regex("\\s"), "")
        if (clean.isEmpty()) return Parsed(null)
        val match = pattern.matchEntire(clean) ?: return null
        val euros = match.groupValues[1].toLong()
        val cents = match.groupValues[2].padEnd(2, '0').ifEmpty { "00" }.toLong()
        return (euros * 100 + cents).takeIf { it <= MAX_CENTS }?.let(::Parsed)
    }

    data class Parsed(val cents: Long?)

    /** 2350 → « 23,50 € », 2300 → « 23 € ». */
    fun format(cents: Long): String {
        val euros = cents / 100
        val rest = cents % 100
        return if (rest == 0L) "$euros €" else "$euros,${rest.toString().padStart(2, '0')} €"
    }

    /** Pour pré-remplir le champ : 2350 → « 23,50 ». */
    fun input(cents: Long?): String = cents?.let { format(it).removeSuffix(" €") }.orEmpty()
}

/** Le jour d'une visite (epoch day). */
object VisitDate {
    /** Date inconnue : une visite importée d'une liste « déjà visités », que l'on peut dater ensuite. */
    const val UNKNOWN = 0L

    fun isKnown(epochDay: Long) = epochDay != UNKNOWN
}

/** [comment] est commun à tous les membres ; [opinion] est l'avis de celui qui écrit (AJI-164). */
data class VisitDraft(val dateEpochDay: Long, val price: String = "", val comment: String = "", val opinion: String = "")

/** [partySize] : combien à table, [invitedBy] : l'id du membre ou de la personne qui a invité, vide si personne (AJI-102). */
data class VisitFields(
    val dateEpochDay: Long,
    val pricePaidCents: Long?,
    val comment: String,
    val opinion: String = "",
    val partySize: Int? = null,
    val invitedBy: String = "",
)

/** De haut en bas de l'écran : le premier est celui qu'on montre. */
enum class VisitError { FUTURE_DATE, INVALID_PRICE, OPINION_TOO_LONG, TOO_LONG }

object VisitForm {
    const val COMMENT_MAX = 2000
    const val OPINION_MAX = 2000

    sealed interface Result {
        data class Valid(val fields: VisitFields) : Result
        data class Invalid(val errors: Set<VisitError>) : Result
    }

    /** @param today le jour courant (epoch day) : une visite ne peut pas être dans le futur (un jour de marge pour les fuseaux). */
    fun validate(draft: VisitDraft, today: Long): Result {
        val errors = mutableSetOf<VisitError>()
        if (draft.dateEpochDay > today + 1) errors += VisitError.FUTURE_DATE
        val price = Money.parse(draft.price)
        if (price == null) errors += VisitError.INVALID_PRICE
        val comment = RestaurantForm.text(draft.comment)
        if (comment.length > COMMENT_MAX) errors += VisitError.TOO_LONG
        val opinion = RestaurantForm.text(draft.opinion)
        if (opinion.length > OPINION_MAX) errors += VisitError.OPINION_TOO_LONG
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        return Result.Valid(VisitFields(draft.dateEpochDay, price!!.cents, comment, opinion))
    }
}
