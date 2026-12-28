package app.ajimi.data.takeout

import app.ajimi.data.RestaurantRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.restaurant.RestaurantMerges
import app.ajimi.domain.takeout.ExistingRestaurant
import app.ajimi.domain.takeout.NewRestaurant
import app.ajimi.domain.takeout.NotebookPlaces
import app.ajimi.domain.takeout.TakeoutImportPlan
import app.ajimi.domain.visit.VisitDate
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import javax.inject.Inject

/** Écrit dans le carnet ce qu'a prévu [TakeoutImportPlan], par le journal comme toute modification. */
class TakeoutImporter @Inject constructor(
    private val restaurants: RestaurantRepository,
    private val visits: VisitRepository,
    private val session: NotebookSession,
) {
    suspend fun notebook(): NotebookPlaces {
        val lists = restaurants.observeLists().first()
        val deleted = restaurants.deletedLinks()
        val merges = RestaurantMerges.resolve(deleted.mapNotNull { row -> row.mergedInto?.let { row.id to it } }.toMap()).targets
        val active = (lists.toTry + lists.tried).map { it.restaurant.id }.toSet()
        // Une fiche fusionnée vit dans celle qui la remplace, sauf si celle-ci a été supprimée à son tour.
        val (merged, discarded) = deleted.filter { it.url.isNotEmpty() }.partition { merges[it.id] in active }
        val mergedUrls = merged.groupBy({ merges[it.id] }, { it.url })

        fun existing(summary: RestaurantSummary, tried: Boolean) = with(summary.restaurant) {
            ExistingRestaurant(
                id,
                name,
                sourceUrl,
                tried,
                address.ifEmpty { district },
                latitude,
                longitude,
                mergedUrls[id].orEmpty(),
            )
        }
        return NotebookPlaces(
            restaurants = lists.toTry.map { existing(it, tried = false) } + lists.tried.map { existing(it, tried = true) },
            discardedUrls = discarded.map { it.url }.toSet(),
        )
    }

    /**
     * Écrit par paquets de [CHUNK], chacun en une transaction (AJI-92) : un import interrompu garde les paquets finis,
     * et aucun lieu à moitié écrit (un resto « testé » sans sa visite).
     * @param onProgress appelé avec (fait, total).
     */
    suspend fun apply(plan: TakeoutImportPlan, onProgress: (Int, Int) -> Unit) = session.quietly {
        val steps: List<suspend () -> Unit> = plan.toCreate.map { new -> suspend { create(new) } } +
            plan.toMarkTried.map { id -> suspend { emptyVisit(id) } }
        var done = 0
        steps.chunked(CHUNK).forEach { chunk ->
            withContext(NonCancellable) { session.together { chunk.forEach { it() } } }
            done += chunk.size
            onProgress(done, steps.size)
            yield()
        }
    }

    private suspend fun create(new: NewRestaurant) {
        val id = restaurants.save(
            id = null,
            fields = new.place.fields ?: RestaurantFields(
                name = new.place.name,
                address = "",
                district = "",
                cuisine = "",
                priceLevel = null,
                tags = emptyList(),
                recommendedBy = "",
                note = new.place.note,
                sourceUrl = new.place.url,
            ),
        )
        if (new.tried) emptyVisit(id)
    }

    private suspend fun emptyVisit(restaurantId: String) {
        visits.save(null, restaurantId, VisitFields(VisitDate.UNKNOWN, pricePaidCents = null, comment = ""))
    }

    private companion object {
        const val CHUNK = 100
    }
}
