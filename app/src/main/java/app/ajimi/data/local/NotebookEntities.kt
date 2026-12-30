package app.ajimi.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import app.ajimi.domain.hours.Closures
import app.ajimi.domain.person.Diets
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.visit.Foreign
import kotlinx.serialization.Serializable
import java.time.LocalDate

// Les entités du carnet. Chacune est aussi @Serializable : le journal les manipule en JSON,
// avec les noms de propriétés comme noms de champs. Renommer une propriété change donc le format
// du journal : il faut alors monter JournalEntry.SCHEMA_VERSION et prévoir la conversion.
// Toutes les propriétés sauf l'id ont une valeur par défaut, pour qu'un état partiel reste lisible.
// Les dates sont en millisecondes depuis l'époque Unix ; les jours en « epoch day ».

@Serializable
@Entity(tableName = "member")
data class MemberEntity(@PrimaryKey val id: String, val name: String = "", val deletedAt: Long? = null)

@Serializable
@Entity(tableName = "restaurant", indices = [Index("deletedAt")])
data class RestaurantEntity(
    @PrimaryKey val id: String,
    val name: String = "",
    val address: String = "",
    val district: String = "",
    val cuisine: String = "",
    /** 1 à 4 (€ à €€€€), ou inconnu. */
    val priceLevel: Int? = null,
    val tags: List<String> = emptyList(),
    val recommendedBy: String = "",
    val note: String = "",
    val sourceUrl: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** Horaires au format OpenStreetMap `opening_hours`, ou un texte libre si on ne sait pas le lire. */
    @ColumnInfo(defaultValue = "") val openingHours: String = "",
    /** Voir [PlaceStatus.wire] : vide si ouvert. */
    @ColumnInfo(defaultValue = "") val placeStatus: String = "",
    @ColumnInfo(defaultValue = "") val phone: String = "",
    @ColumnInfo(defaultValue = "") val bookingUrl: String = "",
    /** Le Place ID de Google (AJI-105), vide tant qu'il n'est pas retrouvé. Rien d'autre de Google n'est gardé. */
    @ColumnInfo(defaultValue = "") val placeId: String = "",
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
    /** Les jours de fermeture, « 2027-08-01/2027-08-15 » (AJI-97) : voir [Closures]. */
    @ColumnInfo(defaultValue = "[]") val closures: List<String> = emptyList(),
    /** Les régimes auxquels il convient (AJI-163) : voir [Diets]. */
    @ColumnInfo(defaultValue = "[]") val diets: List<String> = emptyList(),
) {
    val status: PlaceStatus get() = PlaceStatus.of(placeStatus)

    /** Ni fermé, ni en travaux, ni en congés ce jour-là. */
    fun isAvailable(day: LocalDate): Boolean = status.isAvailable && Closures.on(closures, day) == null
}

@Serializable
@Entity(tableName = "visit", indices = [Index("restaurantId"), Index("deletedAt")])
data class VisitEntity(
    @PrimaryKey val id: String,
    val restaurantId: String = "",
    val dateEpochDay: Long = 0,
    val pricePaidCents: Long? = null,
    val comment: String = "",
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
    /** Commencée à table, à compléter plus tard, par n'importe quel membre (AJI-99). */
    @ColumnInfo(defaultValue = "0") val inProgress: Boolean = false,
    /** Combien à table, pour la part de chacun ; `null` si on ne l'a pas dit (AJI-102). */
    val partySize: Int? = null,
    /** L'id du membre ou de la personne qui a invité, vide si personne (AJI-102). */
    @ColumnInfo(defaultValue = "") val invitedBy: String = "",
    /** Payée dans une autre devise (AJI-161) : son code, le montant sur place et le taux. [pricePaidCents] reste en euros. */
    @ColumnInfo(defaultValue = "") val currency: String = "",
    val localPriceCents: Long? = null,
    val perEuro: Double? = null,
    /** L'année seule, quand [dateEpochDay] est inconnu (AJI-175) : voir [VisitDate]. */
    val visitYear: Int? = null,
) {
    val foreign: Foreign? get() = Foreign.of(currency, localPriceCents, perEuro)
}

@Serializable
@Entity(tableName = "dish", indices = [Index("visitId")])
data class DishEntity(
    @PrimaryKey val id: String,
    val visitId: String = "",
    val name: String = "",
    val comment: String = "",
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
)

/**
 * La note d'un membre pour une visite ou un plat, de 1 à 10.
 * Son id est déduit de (cible, membre) : un membre n'a qu'une note par cible, sur tous les téléphones.
 */
@Serializable
@Entity(tableName = "rating", indices = [Index("targetId"), Index("memberId")])
data class RatingEntity(
    @PrimaryKey val id: String,
    val targetType: String = "",
    val targetId: String = "",
    val memberId: String = "",
    val score: Int = 0,
    val deletedAt: Long? = null,
) {
    companion object {
        const val TARGET_VISIT = "visit"
        const val TARGET_DISH = "dish"
        fun idFor(targetType: String, targetId: String, memberId: String) = "$targetType:$targetId:$memberId"
    }
}

/**
 * L'avis d'un membre sur une visite (AJI-164). Son id est déduit de (visite, membre) : chacun n'écrit que sa ligne, et deux
 * avis donnés hors ligne ne s'écrasent pas, contrairement au commentaire commun de la visite.
 */
@Serializable
@Entity(tableName = "visit_opinion", indices = [Index("visitId")])
data class VisitOpinionEntity(
    @PrimaryKey val id: String,
    val visitId: String = "",
    val memberId: String = "",
    val text: String = "",
    val deletedAt: Long? = null,
) {
    companion object {
        fun idFor(visitId: String, memberId: String) = "opinion:$visitId:$memberId"
    }
}

@Serializable
@Entity(tableName = "person", indices = [Index("deletedAt")])
data class PersonEntity(
    @PrimaryKey val id: String,
    val name: String = "",
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
    /** Ses régimes et contraintes (AJI-163) : voir [Diets]. */
    @ColumnInfo(defaultValue = "[]") val diets: List<String> = emptyList(),
)

/** « Avec qui » : une personne présente à une visite. Id déduit de (visite, personne). */
@Serializable
@Entity(tableName = "visit_person", indices = [Index("visitId"), Index("personId")])
data class VisitPersonEntity(
    @PrimaryKey val id: String,
    val visitId: String = "",
    val personId: String = "",
    val deletedAt: Long? = null,
) {
    companion object {
        fun idFor(visitId: String, personId: String) = "$visitId:$personId"
    }
}

@Serializable
@Entity(tableName = "photo", indices = [Index("visitId"), Index("sha256"), Index("restaurantId")])
data class PhotoEntity(
    @PrimaryKey val id: String,
    val visitId: String = "",
    /** Empreinte du fichier WebP, qui sert aussi de nom au fichier sur le téléphone, le dossier et le serveur. */
    val sha256: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
    /** Le resto d'une photo prise sans visite (AJI-160) ; vide pour celle d'une visite, qui suit [visitId]. */
    @ColumnInfo(defaultValue = "") val restaurantId: String = "",
    /** Voir `PhotoKind` ; vide pour la photo d'une visite. */
    @ColumnInfo(defaultValue = "") val kind: String = "",
)

/**
 * Une sortie prévue, partagée entre les membres du carnet. [restaurantId] vide : resto pas encore choisi,
 * c'est [title] qui la nomme. Le rappel ([reminderMinutes] avant) est notifié sur chaque téléphone.
 */
@Serializable
@Entity(tableName = "outing", indices = [Index("dateEpochDay"), Index("deletedAt")])
data class OutingEntity(
    @PrimaryKey val id: String,
    val restaurantId: String = "",
    val title: String = "",
    val dateEpochDay: Long = 0,
    val minuteOfDay: Int = 20 * 60,
    val note: String = "",
    val reminderMinutes: Int? = null,
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
)

/**
 * Un type de cuisine ajouté, renommé ou retiré de la liste ; la liste de départ est dans `Cuisines.DEFAULTS`.
 * Son id est déduit de son nom. Les restos gardent le nom du type, pas son id.
 */
@Serializable
@Entity(tableName = "cuisine")
data class CuisineEntity(@PrimaryKey val id: String, val name: String = "", val createdAt: Long = 0, val deletedAt: Long? = null)

/** Une liste thématique du carnet (AJI-100) : « Anniversaires », « Tokyo 2027 »… */
@Serializable
@Entity(tableName = "theme_list")
data class ThemeListEntity(@PrimaryKey val id: String, val name: String = "", val createdAt: Long = 0, val deletedAt: Long? = null)

/** Un plat à goûter la prochaine fois dans un resto (AJI-98). Id déduit de (resto, nom) : voir DishWishes.idFor. */
@Serializable
@Entity(tableName = "dish_wish", indices = [Index("restaurantId")])
data class DishWishEntity(
    @PrimaryKey val id: String,
    val restaurantId: String = "",
    val name: String = "",
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
)

/**
 * Ce qu'on a décidé de deux fiches qui se ressemblent (AJI-57). [same] : [firstId] a été fusionnée dans [secondId] (id :
 * RestaurantMerges.idFor), et ce qu'on y range encore doit suivre. Sinon : deux restos différents, à ne plus proposer.
 */
@Serializable
@Entity(tableName = "restaurant_verdict")
data class RestaurantVerdictEntity(
    @PrimaryKey val id: String,
    val firstId: String = "",
    val secondId: String = "",
    val same: Boolean = false,
    val createdAt: Long = 0,
    val deletedAt: Long? = null,
)

/** Les choix d'un membre pour une soirée (AJI-103) : au plus 3 restos. Id déduit de (soirée, membre). */
@Serializable
@Entity(tableName = "tonight_vote", indices = [Index("evening")])
data class TonightVoteEntity(
    @PrimaryKey val id: String,
    val memberId: String = "",
    val evening: Long = 0,
    val restaurantIds: List<String> = emptyList(),
    val deletedAt: Long? = null,
)

/** Un resto rangé dans une liste thématique. Id déduit de (liste, resto) : un seul lien par couple. */
@Serializable
@Entity(tableName = "theme_list_item", indices = [Index("listId"), Index("restaurantId")])
data class ThemeListItemEntity(
    @PrimaryKey val id: String,
    val listId: String = "",
    val restaurantId: String = "",
    val deletedAt: Long? = null,
)

/** Les réglages que tous les membres partagent (AJI-162). Une seule ligne, au même id sur tous les téléphones. */
@Serializable
@Entity(tableName = "notebook_settings")
data class NotebookSettingsEntity(
    @PrimaryKey val id: String = ID,
    /** Le plafond des additions du mois ; `null` sans plafond. */
    val monthlyCapCents: Long? = null,
    val deletedAt: Long? = null,
) {
    companion object {
        const val ID = "notebook"
    }
}

/** Horloge du dernier changement retenu, champ par champ (dernière écriture gagnante). */
@Entity(tableName = "field_clock", primaryKeys = ["entityType", "entityId", "field"])
data class FieldClockEntity(val entityType: String, val entityId: String, val field: String, val hlc: String)

/** Le journal local : les changements faits ici (à envoyer) et ceux reçus des autres membres. */
// AJI-95 : « applied, hlc » sert la relecture des entrées en attente, faite à chaque synchro.
@Entity(tableName = "journal", indices = [Index("pushed"), Index("hlc"), Index("applied", "hlc")])
data class JournalEntryEntity(
    @PrimaryKey val id: String,
    val notebookId: String,
    val authorId: String,
    val hlc: String,
    val schemaVersion: Int,
    val entityType: String,
    val entityId: String,
    /** Les champs changés, en JSON. */
    val fields: String,
    val pushed: Boolean,
    val applied: Boolean,
)
