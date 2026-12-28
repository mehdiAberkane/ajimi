package app.ajimi.data.backup

import app.ajimi.data.local.DishEntity
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.local.VisitOpinionEntity
import app.ajimi.domain.backup.CsvWriter
import app.ajimi.domain.journal.FieldBounds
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
) {
    private val restaurantNames = restaurants.associate { it.id to it.name }
    private val visitsById = visits.associateBy { it.id }
    private val scores = ratings.groupBy { it.targetType to it.targetId }
        .mapValues { (_, list) -> list.associate { it.memberId to it.score } }
    private val opinionTexts = opinions.associate { (it.visitId to it.memberId) to it.text }
    private val raters = members.filter { it.deletedAt == null }

    fun restaurants(): String = CsvWriter.table(
        listOf(
            "Nom", "Adresse", "Quartier", "Cuisine", "Prix",
            "Tags", "Recommandé par", "Note", "Horaires", "Lien",
            "Latitude", "Longitude", "État", "Téléphone", "Réservation",
        ),
        restaurants.map {
            listOf(
                it.name, it.address, it.district, it.cuisine, it.priceLevel?.let { level -> "€".repeat(level) }.orEmpty(),
                it.tags.joinToString(", "), it.recommendedBy, it.note, it.openingHours, it.sourceUrl,
                it.latitude?.toString().orEmpty(), it.longitude?.toString().orEmpty(),
                statusName(it.status), it.phone, it.bookingUrl,
            )
        },
    )

    fun visits(): String = CsvWriter.table(
        listOf("Restaurant", "Date", "Prix payé (€)") + raters.map { "Note ${it.name}" } + raters.map { "Critères ${it.name}" } +
            raters.map { "Avis ${it.name}" } + "Commentaire",
        visits.filter { it.restaurantId in restaurantNames }.map {
            listOf(restaurantNames.getValue(it.restaurantId), date(it.dateEpochDay), euros(it.pricePaidCents)) +
                notes(RatingEntity.TARGET_VISIT, it.id) + criteria(it.id) +
                raters.map { member -> opinionTexts[it.id to member.id].orEmpty() } + it.comment
        },
    )

    fun dishes(): String = CsvWriter.table(
        listOf("Restaurant", "Date", "Plat") + raters.map { "Note ${it.name}" } + "Commentaire",
        dishes.mapNotNull { dish ->
            val visit = visitsById[dish.visitId] ?: return@mapNotNull null
            val restaurant = restaurantNames[visit.restaurantId] ?: return@mapNotNull null
            listOf(restaurant, date(visit.dateEpochDay), dish.name) + notes(RatingEntity.TARGET_DISH, dish.id) + dish.comment
        },
    )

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
        fun date(epochDay: Long): String = if (VisitDate.isKnown(epochDay)) FieldBounds.day(epochDay).toString() else ""

        /** 2350 → « 23,50 ». */
        fun euros(cents: Long?): String = cents?.let { "%d,%02d".format(it / 100, it % 100) }.orEmpty()
    }
}
