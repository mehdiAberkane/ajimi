package app.ajimi.data.takeout

import app.ajimi.data.RestaurantRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.journal.NotebookSession
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.takeout.ExistingRestaurant
import app.ajimi.domain.takeout.NewRestaurant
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
    suspend fun existing(): List<ExistingRestaurant> = restaurants.observeLists().first().let { lists ->
        lists.toTry.map { ExistingRestaurant(it.restaurant.id, it.restaurant.name, it.restaurant.sourceUrl, tried = false) } +
            lists.tried.map { ExistingRestaurant(it.restaurant.id, it.restaurant.name, it.restaurant.sourceUrl, tried = true) }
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
            fields = RestaurantFields(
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
