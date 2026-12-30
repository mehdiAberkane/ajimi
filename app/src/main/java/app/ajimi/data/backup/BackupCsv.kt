package app.ajimi.data.backup

import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.PersonEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.local.VisitOpinionEntity
import app.ajimi.domain.backup.CsvWriter
import app.ajimi.domain.journal.FieldBounds
import app.ajimi.domain.person.Diets
import app.ajimi.domain.restaurant.PlaceStatus
import app.ajimi.domain.visit.Criterion
import app.ajimi.domain.visit.VisitDate

/** Les copies lisibles du carnet, pour un tableur. Elles ne servent pas à la restauration. */
internal class BackupCsv(
    private val members: List<MemberEntity>,
    private val restaurants: List<RestaurantEntity>,
    private val visits: List<VisitEntity>,
    private val dishes: List<DishEntity>,
    ratings: List<RatingEntity>,
    opinions: List<VisitOpinionEntity> = emptyList(),
    persons: List<PersonEntity> = emptyList(),
) {
    private val restaurantsById = restaurants.associateBy { it.id }
    private val visitsById = visits.associateBy { it.id }
    private val scores = ratings.groupBy { it.targetType to it.targetId }
        .mapValues { (_, list) -> list.associate { it.memberId to it.score } }
    private val opinionTexts = opinions.associate { (it.visitId to it.memberId) to it.text }

    /** Qui peut avoir invité : un membre ou une personne, même partis depuis (AJI-102). */
    private val inviters = members.associate { it.id to it.name } + persons.associate { it.id to it.name }

    /** Les membres d'aujourd'hui, et les anciens qui ont laissé une note ou un avis (AJI-142). */
    private val raters = (ratings.map { it.memberId } + opinions.map { it.memberId }).toSet()
        .let { authors -> members.filter { it.deletedAt == null || it.id in authors } }

    /** Le titre des colonnes de chacun : son nom, numéroté si plusieurs ont le même. */
    private val raterNames = raters.map { member ->
        val sameName = raters.filter { it.name == member.name }.sortedBy { it.id }
        if (sameName.size == 1) member.name else "${member.name} (${sameName.indexOf(member) + 1})"
    }

    fun restaurants(): String = CsvWriter.table(
        listOf(
            "Nom", "Adresse", "Quartier", "Cuisine", "Prix",
            "Tags", "Recommandé par", "Note", "Horaires", "Fermetures", "Lien",
            "Latitude", "Longitude", "État", "Téléphone", "Réservation", "Régimes", "Identifiant",
        ),
        restaurants.map {
            listOf(
                it.name, it.address, it.district, it.cuisine, it.priceLevel?.let { level -> "€".repeat(level) }.orEmpty(),
                it.tags.joinToString(", "), it.recommendedBy, it.note, it.openingHours, it.closures.joinToString(", "), it.sourceUrl,
                it.latitude?.toString().orEmpty(), it.longitude?.toString().orEmpty(),
                statusName(it.status), it.phone, it.bookingUrl, Diets.format(it.diets), it.id,
            )
        },
    )

    fun visits(): String = CsvWriter.table(
        listOf("Restaurant", "Date", "Prix payé (€)", "Personnes", "Invité par") + raterNames.map { "Note $it" } +
            raterNames.map { "Critères $it" } +
            raterNames.map { "Avis $it" } + "Commentaire" + PLACE + listOf("Prix sur place", "Devise"),
        visits.filter { it.restaurantId in restaurantsById }.map {
            val restaurant = restaurantsById.getValue(it.restaurantId)
            listOf(
                restaurant.name,
                date(it),
                euros(it.pricePaidCents),
                it.partySize?.toString().orEmpty(),
                inviters[it.invitedBy].orEmpty(),
            ) +
                notes(RatingEntity.TARGET_VISIT, it.id) + criteria(it.id) +
                raters.map { member -> opinionTexts[it.id to member.id].orEmpty() } + it.comment + place(restaurant) +
                listOf(euros(it.foreign?.localCents), it.foreign?.currency.orEmpty())
        },
    )

    fun dishes(): String = CsvWriter.table(
        listOf("Restaurant", "Date", "Plat") + raterNames.map { "Note $it" } + "Commentaire" + PLACE,
        dishes.mapNotNull { dish ->
            val visit = visitsById[dish.visitId] ?: return@mapNotNull null
            val restaurant = restaurantsById[visit.restaurantId] ?: return@mapNotNull null
            listOf(restaurant.name, date(visit), dish.name) + notes(RatingEntity.TARGET_DISH, dish.id) + dish.comment +
                place(restaurant)
        },
    )

    private fun place(restaurant: RestaurantEntity) = listOf(restaurant.district, restaurant.id)

    private fun notes(type: String, id: String): List<String> = raters.map { scores[type to id]?.get(it.id)?.toString().orEmpty() }

    /** « Cuisine 8, Calme 6 », une colonne par membre. */
    private fun criteria(visitId: String): List<String> = raters.map { member ->
        Criterion.entries.mapNotNull { c ->
            scores[c.target to visitId]?.get(member.id)?.let { "${criterionName(c)} $it" }
        }.joinToString(", ")
    }

    private fun criterionName(criterion: Criterion) = when (criterion) {
        Criterion.FOOD -> "Cuisine"
        Criterion.SERVICE -> "Service"
        Criterion.MOOD -> "Ambiance"
        Criterion.CALM -> "Calme"
        Criterion.VALUE -> "Qualité-prix"
    }

    private fun statusName(status: PlaceStatus) = when (status) {
        PlaceStatus.OPEN -> ""
        PlaceStatus.WORKS -> "En travaux"
        PlaceStatus.CLOSED -> "Fermé définitivement"
    }

    companion object {
        /** De quoi distinguer deux restos de même nom ; l'identifiant est aussi dans `restaurants.csv`. */
        private val PLACE = listOf("Quartier", "Identifiant du resto")

        /** « 2026-12-30 », « 2026 » pour une année seule, ou rien. */
        private fun date(visit: VisitEntity): String = if (VisitDate.isKnown(
                visit.dateEpochDay,
            )
        ) {
            FieldBounds.day(visit.dateEpochDay).toString()
        } else {
            visit.visitYear?.toString().orEmpty()
        }

        /** 2350 → « 23,50 ». */
        fun euros(cents: Long?): String = cents?.let { "%d,%02d".format(it / 100, it % 100) }.orEmpty()
    }
}
