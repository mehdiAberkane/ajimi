package app.ajimi.data.booklet

import app.ajimi.data.DishRepository
import app.ajimi.data.ThemeListRepository
import app.ajimi.data.VisitRepository
import app.ajimi.data.local.MemberDao
import app.ajimi.data.local.PhotoDao
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.local.VisitDao
import app.ajimi.data.local.VisitEntity
import app.ajimi.domain.booklet.Booklet
import app.ajimi.domain.booklet.BookletDish
import app.ajimi.domain.booklet.BookletPlace
import app.ajimi.domain.booklet.BookletVisit
import app.ajimi.domain.text.TextKey
import app.ajimi.domain.visit.Score
import app.ajimi.domain.visit.VisitDate
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Ce que contient un livret (AJI-165). Il est fait pour être donné : comme pour une fiche partagée, ni les commentaires, ni
 * les avis, ni avec qui on y est allé.
 */
class BookletSource @Inject constructor(
    private val lists: ThemeListRepository,
    private val visits: VisitRepository,
    private val dishes: DishRepository,
    private val restaurantDao: RestaurantDao,
    private val visitDao: VisitDao,
    private val photoDao: PhotoDao,
    private val memberDao: MemberDao,
) {
    /** Les restos d'une liste, par nom, avec toutes leurs visites. */
    suspend fun ofList(listId: String, title: String): Booklet {
        val ids = lists.observeMemberships().first().filterValues { of -> of.any { it.listId == listId } }.keys
        return Booklet(title, places(ids) { true }.sortedBy { TextKey.of(it.name) })
    }

    /** Les restos visités une année, dans l'ordre où on y est allé, avec les visites de cette année-là. */
    suspend fun ofYear(year: Int, title: String): Booklet {
        val ids = visitDao.observeAllForStats().first().filter { VisitDate.year(it.dateEpochDay, it.visitYear) == year }
            .map { it.restaurantId }.toSet()
        val places = places(ids) { VisitDate.year(it.dateEpochDay, it.visitYear) == year }
        return Booklet(title, places.sortedBy { place -> place.visits.minOfOrNull(::sortDay) })
    }

    private fun sortDay(visit: BookletVisit) = VisitDate.sortDay(visit.epochDay, visit.year)

    private suspend fun places(ids: Set<String>, isWanted: (VisitEntity) -> Boolean): List<BookletPlace> {
        val names = memberDao.observeActive().first().associate { it.id to it.name }
        return ids.mapNotNull { id ->
            val place = restaurantDao.get(id) ?: return@mapNotNull null
            val dishesOf = dishes.observeForRestaurant(id).first().groupBy { it.dish.visitId }
            val photosOf = photoDao.observeForRestaurant(id).first().groupBy({ it.visitId }, { it.sha256 })
            BookletPlace(
                name = place.name,
                details = listOf(place.cuisine, place.priceLevel?.let { "€".repeat(it.coerceIn(1, 4)) }.orEmpty(), place.district)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                address = place.address,
                visits = visits.observeForRestaurant(id).first().filter { isWanted(it.visit) }.map { v ->
                    BookletVisit(
                        epochDay = v.visit.dateEpochDay,
                        scores = v.scores.mapNotNull { (member, score) -> names[member]?.let { it to score } }.sortedBy { it.first },
                        dishes = dishesOf[v.visit.id].orEmpty().map { BookletDish(it.dish.name, Score.average(it.scores.values)) },
                        photos = photosOf[v.visit.id].orEmpty(),
                        year = v.visit.visitYear,
                    )
                }.sortedBy(::sortDay),
            )
        }
    }
}
