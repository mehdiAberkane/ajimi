package app.ajimi.domain.visit

import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.restaurant.RestaurantForm
import java.time.LocalDate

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

/**
 * Quand a eu lieu une visite : un jour (epoch day), une année seule, ou rien (AJI-175). L'année n'est lue que sans jour : un
 * téléphone pas à jour, qui ne la connaît pas, voit « Date inconnue » et peut encore donner un jour.
 */
object VisitDate {
    /** Pas de jour : date oubliée, année seule, ou visite importée d'une liste « déjà visités ». */
    const val UNKNOWN = 0L

    fun isKnown(epochDay: Long) = epochDay != UNKNOWN

    /** L'année de la visite, qu'on ait le jour ou l'année seule ; `null` si on ne sait rien. */
    fun year(epochDay: Long, year: Int?): Int? = if (isKnown(epochDay)) FieldBounds.day(epochDay).year else year

    /** Pour ranger les visites : une année seule va avec cette année-là, et [UNKNOWN] reste tel quel. */
    fun sortDay(epochDay: Long, year: Int?): Long =
        if (isKnown(epochDay) || year == null) epochDay else LocalDate.of(year, 1, 1).toEpochDay()
}

/** [comment] est commun à tous les membres ; [opinion] est l'avis de celui qui écrit (AJI-164). */
data class VisitDraft(
    val dateEpochDay: Long,
    val price: String = "",
    val comment: String = "",
    val opinion: String = "",
    /** La devise de [price] (AJI-161), vide pour l'euro, et combien d'unités font 1 €. */
    val currency: String = "",
    val rate: String = "",
    /** L'année seule, quand le jour est inconnu. */
    val year: Int? = null,
)

/** [pricePaidCents] : toujours en euros. [foreign] : ce qu'on a payé sur place (AJI-161). [partySize] : combien à table, [invitedBy] : l'id du membre ou de la personne qui a invité, vide si personne (AJI-102). */
data class VisitFields(
    val dateEpochDay: Long,
    val pricePaidCents: Long?,
    val comment: String,
    val opinion: String = "",
    val partySize: Int? = null,
    val invitedBy: String = "",
    val foreign: Foreign? = null,
    val year: Int? = null,
)

/** De haut en bas de l'écran : le premier est celui qu'on montre. */
enum class VisitError { FUTURE_DATE, INVALID_PRICE, INVALID_RATE, OPINION_TOO_LONG, TOO_LONG }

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
        val year = draft.year.takeUnless { VisitDate.isKnown(draft.dateEpochDay) }
        if (draft.dateEpochDay > today + 1 || (year ?: 0) > FieldBounds.day(today + 1).year) errors += VisitError.FUTURE_DATE
        val abroad = draft.currency.isNotEmpty() && draft.price.isNotBlank()
        val foreign = if (abroad) foreign(draft) else null
        val price = if (abroad) foreign?.let { Money.Parsed(it.euroCents) } else Money.parse(draft.price)
        when {
            abroad && Foreign.parseAmount(draft.price) == null -> errors += VisitError.INVALID_PRICE
            abroad && foreign == null -> errors += VisitError.INVALID_RATE
            price == null || (price.cents ?: 0) > Money.MAX_CENTS -> errors += VisitError.INVALID_PRICE
        }
        val comment = RestaurantForm.text(draft.comment)
        if (comment.length > COMMENT_MAX) errors += VisitError.TOO_LONG
        val opinion = RestaurantForm.text(draft.opinion)
        if (opinion.length > OPINION_MAX) errors += VisitError.OPINION_TOO_LONG
        if (errors.isNotEmpty()) return Result.Invalid(errors)
        return Result.Valid(VisitFields(draft.dateEpochDay, price!!.cents, comment, opinion, foreign = foreign, year = year))
    }

    private fun foreign(draft: VisitDraft): Foreign? =
        Foreign.of(draft.currency, Foreign.parseAmount(draft.price), Foreign.parseRate(draft.rate))

    /** Le prix saisi, en centimes d'euro ; `null` s'il est vide ou illisible. */
    fun euroCents(draft: VisitDraft): Long? =
        if (draft.currency.isEmpty()) Money.parse(draft.price)?.cents else foreign(draft)?.euroCents?.takeIf { it <= Money.MAX_CENTS }
}
