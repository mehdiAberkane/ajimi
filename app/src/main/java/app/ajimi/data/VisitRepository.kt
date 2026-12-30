package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.CriterionAverageRow
import app.ajimi.data.local.RatingEntity
import app.ajimi.data.local.VisitDao
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.local.VisitOpinionEntity
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.visit.Criterion
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Une visite, avec la note (de 1 à 10) et l'avis de chaque membre, par id de membre. */
data class VisitWithRatings(
    val visit: VisitEntity,
    val scores: Map<String, Int>,
    /** Les notes par critère : critère → (id du membre → note). */
    val criteria: Map<Criterion, Map<String, Int>> = emptyMap(),
    val opinions: Map<String, String> = emptyMap(),
) {
    val average: Double? get() = Score.average(scores.values)
}

internal fun visitsWithRatings(
    visits: List<VisitEntity>,
    ratings: List<RatingEntity>,
    criterionRatings: List<RatingEntity> = emptyList(),
    opinions: List<VisitOpinionEntity> = emptyList(),
): List<VisitWithRatings> {
    val byVisit = ratings.filter { Score.isValid(it.score) }.groupBy { it.targetId }
    val criteriaByVisit = criterionRatings.filter { Score.isValid(it.score) }.groupBy { it.targetId }
    val opinionsByVisit = opinions.groupBy { it.visitId }
    return visits.map { visit ->
        val criteria = criteriaByVisit[visit.id].orEmpty()
            .mapNotNull { rating -> Criterion.of(rating.targetType)?.let { it to rating } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, list) -> list.associate { it.memberId to it.score } }
        VisitWithRatings(
            visit,
            byVisit[visit.id].orEmpty().associate { it.memberId to it.score },
            criteria,
            opinionsByVisit[visit.id].orEmpty().associate { it.memberId to it.text },
        )
    }
}

internal fun criteriaByRestaurant(rows: List<CriterionAverageRow>): Map<String, Map<Criterion, Double>> =
    rows.mapNotNull { row -> Criterion.of(row.targetType)?.let { Triple(row.restaurantId, it, row.average) } }
        .groupBy { it.first }
        .mapValues { (_, list) -> list.associate { it.second to it.third } }

@Singleton
class VisitRepository @Inject constructor(
    private val dao: VisitDao,
    private val session: NotebookSession,
    private val ratings: RatingWriter,
) {
    fun observeForRestaurant(restaurantId: String): Flow<List<VisitWithRatings>> = combine(
        dao.observeForRestaurant(restaurantId),
        dao.observeVisitRatings(restaurantId),
        dao.observeCriterionRatings(restaurantId),
        dao.observeOpinions(restaurantId),
        ::visitsWithRatings,
    )

    /** Id du resto → moyenne de chaque critère noté. */
    fun observeCriterionAverages(): Flow<Map<String, Map<Criterion, Double>>> = dao.observeCriterionAverages().map(::criteriaByRestaurant)

    suspend fun get(id: String): VisitEntity? = dao.get(id)

    /** L'id du membre de ce téléphone. */
    suspend fun me(): String = session.memberId()

    suspend fun lastRate(currency: String): Double? = dao.lastRate(currency)

    /** Le resto a une visite datée de [epochDay] ou d'après. */
    suspend fun visitedSince(restaurantId: String, epochDay: Long): Boolean =
        dao.lastVisitDay(restaurantId).let { it != null && it >= epochDay }

    /**
     * Crée une visite ([id] nul) ou en modifie une. [inProgress] : vrai pour la garder « en cours » (AJI-99), faux pour
     * la terminer, `null` pour ne pas y toucher. @return son id.
     */
    suspend fun save(
        id: String?,
        restaurantId: String,
        fields: VisitFields,
        inProgress: Boolean? = null,
        now: Long = System.currentTimeMillis(),
    ): String {
        val before = toEdit(id, id?.let { dao.get(it) })
        val base = before ?: VisitEntity(id = UuidV7.generate(now), restaurantId = restaurantId, createdAt = now)
        val after = base.copy(
            dateEpochDay = fields.dateEpochDay,
            visitYear = fields.year,
            pricePaidCents = fields.pricePaidCents,
            comment = fields.comment,
            partySize = fields.partySize,
            invitedBy = fields.invitedBy,
            currency = fields.foreign?.currency.orEmpty(),
            localPriceCents = fields.foreign?.localCents,
            perEuro = fields.foreign?.perEuro,
            inProgress = inProgress ?: base.inProgress,
        )
        session.save(EntityType.VISIT, after.id, before, after, VisitEntity.serializer())
        return after.id
    }

    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.VISIT, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }

    /** Plusieurs écritures d'une visite (fiche, personnes, notes) : toutes ou aucune, en une transaction (AJI-92). */
    suspend fun <R> together(block: suspend () -> R): R = session.together(block)

    /** Mon avis sur une visite ; vide si je n'en ai pas donné. */
    suspend fun myOpinion(visitId: String): String =
        dao.opinion(VisitOpinionEntity.idFor(visitId, session.memberId()))?.takeIf { it.deletedAt == null }?.text.orEmpty()

    /** Écrit mon avis sur une visite ; vide, il est retiré. Celui des autres membres n'est jamais touché (AJI-164). */
    suspend fun giveOpinion(visitId: String, text: String, now: Long = System.currentTimeMillis()) {
        val me = session.memberId()
        val id = VisitOpinionEntity.idFor(visitId, me)
        val before = dao.opinion(id)
        val base = before ?: VisitOpinionEntity(id = id, visitId = visitId, memberId = me)
        val after = if (text.isEmpty()) {
            if (before == null || before.deletedAt != null) return
            base.copy(text = "", deletedAt = now)
        } else {
            base.copy(text = text, deletedAt = null)
        }
        session.save(EntityType.VISIT_OPINION, id, before, after, VisitOpinionEntity.serializer())
    }

    /** Ma note actuelle pour une visite, ou sur un de ses critères. */
    suspend fun myScore(visitId: String, criterion: Criterion? = null): Int? =
        ratings.mine(criterion?.target ?: RatingEntity.TARGET_VISIT, visitId)

    /** Ma note pour une visite ; `null` la retire. */
    suspend fun rate(visitId: String, score: Int?) = ratings.rate(RatingEntity.TARGET_VISIT, visitId, score)

    /** Ma note sur un critère ; `null` la retire. */
    suspend fun rate(visitId: String, criterion: Criterion, score: Int?) = ratings.rate(criterion.target, visitId, score)
}
