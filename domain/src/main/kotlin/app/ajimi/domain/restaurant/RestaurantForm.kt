package app.ajimi.domain.restaurant

import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.hours.Closures
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.person.Diets
import app.ajimi.domain.text.TextKey
import kotlinx.serialization.Serializable

/** Ce que l'utilisateur a saisi dans la fiche d'un resto, tel quel. */
@Serializable
data class RestaurantDraft(
    val name: String = "",
    val address: String = "",
    val district: String = "",
    val cuisine: String = "",
    val priceLevel: Int? = null,
    val tags: String = "",
    val recommendedBy: String = "",
    val note: String = "",
    /** Le lien d'origine (partage, site) ; jamais téléchargé sans que l'utilisateur l'ouvre. */
    val sourceUrl: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Horaires, de préférence au format OpenStreetMap (« Mo-Fr 12:00-14:30 ») ; le français est accepté. */
    val openingHours: String = "",
    val status: PlaceStatus = PlaceStatus.OPEN,
    val phone: String = "",
    val bookingUrl: String = "",
    /** Voir [Closures]. */
    val closures: List<String> = emptyList(),
    /** Les régimes auxquels il convient : voir [Diets]. */
    val diets: List<String> = emptyList(),
    /** Pour une nouvelle fiche seulement : l'identifiant Google du lieu, voir [GooglePlace]. */
    val placeId: String = "",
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
    val sourceUrl: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val openingHours: String = "",
    val status: PlaceStatus = PlaceStatus.OPEN,
    val phone: String = "",
    val bookingUrl: String = "",
    val closures: List<String> = emptyList(),
    val diets: List<String> = emptyList(),
)

enum class RestaurantError { NAME_REQUIRED, TOO_LONG, INVALID_PRICE, INVALID_LINK, INVALID_PHONE, INVALID_BOOKING }

/** Les champs qui peuvent être refusés, de haut en bas de l'écran. */
enum class RestaurantInput(val max: Int) {
    NAME(RestaurantForm.NAME_MAX),
    ADDRESS(RestaurantForm.ADDRESS_MAX),
    DISTRICT(RestaurantForm.SHORT_MAX),
    CUISINE(RestaurantForm.SHORT_MAX),
    HOURS(OpeningHours.MAX_LENGTH),
    PHONE(PhoneNumber.MAX_LENGTH),
    BOOKING(SharedLink.URL_MAX),
    RECOMMENDED_BY(RestaurantForm.SHORT_MAX),
    NOTE(RestaurantForm.NOTE_MAX),
    LINK(SharedLink.URL_MAX),
}

object RestaurantForm {
    const val NAME_MAX = 100
    const val ADDRESS_MAX = 200
    const val SHORT_MAX = 60
    const val NOTE_MAX = 2000
    const val PRICE_MIN = 1
    const val PRICE_MAX = 4

    sealed interface Result {
        data class Valid(val fields: RestaurantFields) : Result

        /** @param inputs les champs à corriger, de haut en bas ; vide si le refus ne vient pas d'un champ. */
        data class Invalid(val errors: Set<RestaurantError>, val inputs: List<RestaurantInput>) : Result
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
        // Des horaires lisibles sont réécrits au format OSM, sauf s'ils parlent des jours fériés, qui seraient perdus.
        // Les autres sont gardés tels quels, sans « ouvert maintenant ».
        val hoursText = line(draft.openingHours)
        val openingHours = OpeningHours.parse(hoursText)?.takeIf { !it.holidays }?.toOsm() ?: hoursText
        val inputs = mapOf(
            RestaurantInput.NAME to name,
            RestaurantInput.ADDRESS to address,
            RestaurantInput.DISTRICT to district,
            RestaurantInput.CUISINE to cuisine,
            RestaurantInput.HOURS to hoursText,
            RestaurantInput.RECOMMENDED_BY to recommendedBy,
            RestaurantInput.NOTE to note,
        ).filter { (input, text) -> text.length > input.max }.keys.toMutableSet()
        if (inputs.isNotEmpty()) errors += RestaurantError.TOO_LONG
        if (draft.priceLevel != null && draft.priceLevel !in PRICE_MIN..PRICE_MAX) errors += RestaurantError.INVALID_PRICE
        val url = draft.sourceUrl.trim()
        if (url.isNotEmpty() && !SharedLink.isSafeUrl(url)) errors += RestaurantError.INVALID_LINK
        val phone = line(draft.phone)
        if (phone.isNotEmpty() && PhoneNumber.dial(phone) == null) errors += RestaurantError.INVALID_PHONE
        val bookingUrl = draft.bookingUrl.trim()
        if (bookingUrl.isNotEmpty() && !SharedLink.isSafeUrl(bookingUrl)) errors += RestaurantError.INVALID_BOOKING
        if (errors.isNotEmpty()) {
            if (RestaurantError.NAME_REQUIRED in errors) inputs += RestaurantInput.NAME
            if (RestaurantError.INVALID_PHONE in errors) inputs += RestaurantInput.PHONE
            if (RestaurantError.INVALID_BOOKING in errors) inputs += RestaurantInput.BOOKING
            if (RestaurantError.INVALID_LINK in errors) inputs += RestaurantInput.LINK
            return Result.Invalid(errors, inputs.sorted())
        }
        // Des coordonnées incomplètes ou inutilisables ne valent rien : on les oublie.
        val position = LatLng.of(draft.latitude, draft.longitude)
        return Result.Valid(
            RestaurantFields(
                name, address, district, cuisine, draft.priceLevel, Tags.parse(draft.tags), recommendedBy, note,
                sourceUrl = url, latitude = position?.latitude, longitude = position?.longitude,
                openingHours = openingHours, status = draft.status, phone = phone, bookingUrl = bookingUrl,
                closures = Closures.clean(draft.closures), diets = Diets.clean(draft.diets),
            ),
        )
    }

    /** Une ligne : sans caractères de contrôle, espaces regroupés. */
    fun line(raw: String): String = raw.replace(Regex("\\s+"), " ").filterNot(Char::isISOControl).trim()

    /** Un texte libre : les retours à la ligne restent, les autres caractères de contrôle partent. */
    fun text(raw: String): String = raw.replace("\r\n", "\n").filter { it == '\n' || !it.isISOControl() }.trim()
}

object Tags {
    const val MAX_COUNT = 20
    const val MAX_LENGTH = 30

    /** « Ramen, terrasse , ramen » → [Ramen, terrasse] : sans doublons (accents et casse ignorés), bornés. */
    fun parse(text: String): List<String> = text.split(',', ';', '\n')
        .map(RestaurantForm::line)
        .filter { it.isNotEmpty() }
        .map { it.take(MAX_LENGTH).trim() }
        .distinctBy(TextKey::of)
        .take(MAX_COUNT)

    fun format(tags: List<String>): String = tags.joinToString(", ")

    /** Le texte saisi contient-il ce tag, accents et casse ignorés ? */
    fun contains(text: String, tag: String): Boolean = parse(text).any { TextKey.of(it) == TextKey.of(tag) }

    /** Ajoute le tag au texte saisi, ou le retire s'il y est déjà. */
    fun toggle(text: String, tag: String): String {
        val tags = parse(text)
        return format(if (contains(text, tag)) tags.filterNot { TextKey.of(it) == TextKey.of(tag) } else tags + tag)
    }
}
