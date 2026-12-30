package app.ajimi.domain.journal

import app.ajimi.domain.cuisine.Cuisines
import app.ajimi.domain.dish.DishForm
import app.ajimi.domain.geo.LatLng
import app.ajimi.domain.hours.Closures
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.lists.ThemeLists
import app.ajimi.domain.notebook.MemberName
import app.ajimi.domain.outing.OutingForm
import app.ajimi.domain.outing.OutingTime
import app.ajimi.domain.person.Diets
import app.ajimi.domain.person.PersonName
import app.ajimi.domain.photo.PhotoKind
import app.ajimi.domain.restaurant.GooglePlace
import app.ajimi.domain.restaurant.PhoneNumber
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.restaurant.RestaurantForm
import app.ajimi.domain.restaurant.SharedLink
import app.ajimi.domain.restaurant.Tags
import app.ajimi.domain.stats.MonthlyCap
import app.ajimi.domain.tonight.TonightVotes
import app.ajimi.domain.visit.Bill
import app.ajimi.domain.visit.Foreign
import app.ajimi.domain.visit.Money
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitDate
import app.ajimi.domain.visit.VisitForm
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Les valeurs qu'un champ reçu peut prendre, par type d'entité (AJI-39).
 *
 * Le dossier ou le serveur de synchro peut contenir des entrées forgées : une date hors de portée de
 * `LocalDate` ou un horodatage qui déborde ferait planter l'écran ou le démarrage à chaque lancement.
 * On refuse donc à la réception toute valeur que l'app ne pourrait pas produire elle-même.
 * Un champ inconnu (ajouté par une version plus récente) n'est pas contrôlé ici, seulement borné en taille : l'entrée
 * attend une mise à jour de l'app (AJI-112).
 */
object FieldBounds {
    /** Les jours qu'un sélecteur de date permet de choisir (1900 à 2100). */
    val FIRST_DAY: Long = LocalDate.of(1900, 1, 1).toEpochDay()
    val LAST_DAY: Long = LocalDate.of(2100, 12, 31).toEpochDay()

    val YEARS: LongRange = 1900L..2100L

    /** Les horodatages (createdAt, deletedAt), en millisecondes. */
    val LAST_MILLIS: Long = LocalDate.of(2101, 1, 1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

    /** Un rappel au plus une semaine avant la sortie. */
    const val MAX_REMINDER_MINUTES = 7 * 24 * 60L

    /** Largeur et hauteur d'une photo, en pixels. */
    const val MAX_PHOTO_SIDE = 20_000L

    private const val ID_MAX = JournalApplier.MAX_ID_LENGTH
    private val sha256 = Regex("^[0-9a-f]{64}$")

    private sealed interface Rule {
        fun accepts(value: JsonElement): Boolean
    }

    /** Un texte d'au plus [max] caractères. */
    private class Text(val max: Int, val pattern: Regex? = null) : Rule {
        override fun accepts(value: JsonElement) = value is JsonPrimitive && value.isString &&
            value.content.length <= max && (pattern == null || pattern.matches(value.content))
    }

    /** Un entier dans [range], ou rien si [nullable]. */
    private class Whole(val range: LongRange, val nullable: Boolean = false, val also: Set<Long> = emptySet()) : Rule {
        override fun accepts(value: JsonElement): Boolean {
            if (value is JsonNull) return nullable
            val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull ?: return false
            return n in range || n in also
        }
    }

    /** Un nombre fini dans [range], ou rien. */
    private class Decimal(val range: ClosedFloatingPointRange<Double>) : Rule {
        override fun accepts(value: JsonElement): Boolean {
            if (value is JsonNull) return true
            val d = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return false
            return d.isFinite() && d in range
        }
    }

    /** Vrai ou faux. */
    private object Flag : Rule {
        override fun accepts(value: JsonElement) = value is JsonPrimitive && !value.isString && value.booleanOrNull != null
    }

    /** Une liste d'au plus [maxItems] textes. */
    private class Texts(val maxItems: Int, val item: Text) : Rule {
        override fun accepts(value: JsonElement) = value is JsonArray && value.size <= maxItems && value.all(item::accepts)
    }

    private val id = Text(ID_MAX)
    private val timestamp = Whole(0..LAST_MILLIS)
    private val deletedAt = Whole(0..LAST_MILLIS, nullable = true)
    private val day = Whole(FIRST_DAY..LAST_DAY)

    /** Pas de liste fermée : un régime ajouté plus tard ne doit pas faire refuser la fiche. */
    private val diets = Texts(Diets.MAX_COUNT, Text(Diets.CODE_MAX, Diets.codePattern))

    private val common = mapOf("id" to id, "createdAt" to timestamp, "deletedAt" to deletedAt)

    private val rules: Map<EntityType, Map<String, Rule>> = mapOf(
        EntityType.MEMBER to mapOf("name" to Text(MemberName.MAX_LENGTH)),
        EntityType.RESTAURANT to mapOf(
            "name" to Text(RestaurantForm.NAME_MAX),
            "address" to Text(RestaurantForm.ADDRESS_MAX),
            "district" to Text(RestaurantForm.SHORT_MAX),
            "cuisine" to Text(RestaurantForm.SHORT_MAX),
            "recommendedBy" to Text(RestaurantForm.SHORT_MAX),
            "note" to Text(RestaurantForm.NOTE_MAX),
            "sourceUrl" to Text(SharedLink.URL_MAX),
            // Pas de liste fermée : un état ajouté plus tard ne doit pas faire refuser la fiche. Lien et numéro
            // sont contrôlés avant d'être ouverts ou composés.
            "placeStatus" to Text(PlaceStatus.WIRE_MAX),
            "phone" to Text(PhoneNumber.MAX_LENGTH),
            "bookingUrl" to Text(SharedLink.URL_MAX),
            "placeId" to Text(GooglePlace.ID_MAX),
            // Réécrites au format OSM, des horaires saisis peuvent allonger un peu.
            "openingHours" to Text(2 * OpeningHours.MAX_LENGTH),
            "closures" to Texts(Closures.MAX_COUNT, Text(Closures.WIRE_LENGTH, Closures.wirePattern)),
            "priceLevel" to Whole(RestaurantForm.PRICE_MIN.toLong()..RestaurantForm.PRICE_MAX.toLong(), nullable = true),
            "tags" to Texts(Tags.MAX_COUNT, Text(Tags.MAX_LENGTH)),
            "diets" to diets,
            "latitude" to Decimal(LatLng.LATITUDES),
            "longitude" to Decimal(LatLng.LONGITUDES),
        ),
        EntityType.VISIT to mapOf(
            "restaurantId" to id,
            // 0 : date inconnue (visite importée d'une liste « déjà visités »).
            "dateEpochDay" to Whole(FIRST_DAY..LAST_DAY, also = setOf(VisitDate.UNKNOWN)),
            "visitYear" to Whole(YEARS, nullable = true),
            "pricePaidCents" to Whole(0..Money.MAX_CENTS, nullable = true),
            "currency" to Text(3, Foreign.codePattern),
            "localPriceCents" to Whole(0..Foreign.MAX_LOCAL_CENTS, nullable = true),
            "perEuro" to Decimal(Foreign.rates),
            "partySize" to Whole(1L..Bill.MAX_PARTY, nullable = true),
            "invitedBy" to id,
            "comment" to Text(VisitForm.COMMENT_MAX),
            "inProgress" to Flag,
        ),
        EntityType.DISH to mapOf(
            "visitId" to id,
            "name" to Text(DishForm.NAME_MAX),
            "comment" to Text(DishForm.COMMENT_MAX),
        ),
        EntityType.RATING to mapOf(
            "targetType" to Text(ID_MAX),
            "targetId" to id,
            "memberId" to id,
            "score" to Whole(Score.MIN.toLong()..Score.MAX.toLong()),
        ),
        EntityType.PERSON to mapOf("name" to Text(PersonName.MAX_LENGTH), "diets" to diets),
        EntityType.VISIT_PERSON to mapOf("visitId" to id, "personId" to id),
        EntityType.PHOTO to mapOf(
            "restaurantId" to id,
            // Pas de liste fermée : un genre ajouté plus tard ne doit pas faire refuser la photo.
            "kind" to Text(PhotoKind.WIRE_MAX),
            "visitId" to id,
            "sha256" to Text(64, sha256),
            "width" to Whole(0..MAX_PHOTO_SIDE),
            "height" to Whole(0..MAX_PHOTO_SIDE),
        ),
        EntityType.OUTING to mapOf(
            "restaurantId" to id,
            "title" to Text(OutingForm.MAX_TITLE),
            "dateEpochDay" to day,
            "minuteOfDay" to Whole(0L until OutingTime.MINUTES_PER_DAY),
            "note" to Text(OutingForm.MAX_NOTE),
            "reminderMinutes" to Whole(0..MAX_REMINDER_MINUTES, nullable = true),
        ),
        EntityType.CUISINE to mapOf("name" to Text(Cuisines.MAX_LENGTH)),
        EntityType.THEME_LIST to mapOf("name" to Text(ThemeLists.MAX_LENGTH)),
        EntityType.THEME_LIST_ITEM to mapOf("listId" to id, "restaurantId" to id),
        EntityType.DISH_WISH to mapOf("restaurantId" to id, "name" to Text(DishForm.NAME_MAX)),
        EntityType.RESTAURANT_VERDICT to mapOf("firstId" to id, "secondId" to id, "same" to Flag),
        EntityType.VISIT_OPINION to mapOf("visitId" to id, "memberId" to id, "text" to Text(VisitForm.OPINION_MAX)),
        EntityType.NOTEBOOK_SETTINGS to mapOf("monthlyCapCents" to Whole(MonthlyCap.bounds, nullable = true)),
        EntityType.TONIGHT_VOTE to mapOf(
            "memberId" to id,
            "evening" to day,
            "restaurantIds" to Texts(TonightVotes.MAX_PICKS, id),
        ),
    ).mapValues { (_, fields) -> common + fields }

    /**
     * Le jour [epochDay], ramené dans les jours que l'app sait écrire : une valeur déjà en base,
     * reçue avant ces contrôles, ne fait plus planter l'écran ou le calcul qui la lit.
     */
    fun day(epochDay: Long): LocalDate = LocalDate.ofEpochDay(epochDay.coerceIn(FIRST_DAY, LAST_DAY))

    /** Vrai si cette version de l'app connaît ce champ. Chaque champ d'une entité doit être dans [rules] : un test le vérifie. */
    fun knows(type: EntityType, field: String): Boolean = field in rules.getValue(type)

    /** Vrai si chaque champ connu de [type] a une valeur que l'app aurait pu écrire. */
    fun accepts(type: EntityType, fields: Map<String, JsonElement>): Boolean {
        val known = rules.getValue(type)
        return fields.all { (name, value) -> known[name]?.accepts(value) ?: true }
    }
}
