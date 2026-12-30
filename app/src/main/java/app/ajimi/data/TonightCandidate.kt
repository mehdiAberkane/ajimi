package app.ajimi.data

import app.ajimi.data.local.RestaurantSummary
import app.ajimi.domain.geo.PlacePosition
import app.ajimi.domain.hours.Closures
import app.ajimi.domain.hours.OpeningHours
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.visit.Criterion

/** Ce resto pour « Ce soir ? », le même dans l'écran et dans le widget. Le widget ne filtre que sur la distance, les horaires et les fermetures. */
internal fun RestaurantSummary.toCandidate(
    personIds: Set<String> = emptySet(),
    criteria: Map<Criterion, Double> = emptyMap(),
    listIds: Set<String> = emptySet(),
) = Candidate(
    id = id,
    name = name,
    district = district,
    cuisine = cuisine,
    priceLevel = priceLevel,
    visitCount = visitCount,
    average = averageScore,
    personIds = personIds,
    hours = OpeningHours.parse(restaurant.openingHours),
    criteria = criteria,
    available = restaurant.status.isAvailable,
    listIds = listIds,
    closures = Closures.parse(restaurant.closures),
    diets = restaurant.diets,
    position = PlacePosition.of(restaurant.latitude, restaurant.longitude, restaurant.sourceUrl),
)
