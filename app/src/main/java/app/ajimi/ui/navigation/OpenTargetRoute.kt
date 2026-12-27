package app.ajimi.ui.navigation

import app.ajimi.data.OpenTarget
import app.ajimi.data.local.OutingRow

/**
 * L'écran où mène une notification, un widget ou un raccourci. [outing] est la sortie visée, telle qu'elle est
 * maintenant : elle a pu changer de resto ou être supprimée depuis la notification.
 * @param visited le resto a déjà une visite de ce jour-là, ou d'après.
 */
internal fun openRoute(target: OpenTarget, outing: OutingRow?, visited: Boolean = false): Any = when (target) {
    OpenTarget.Tonight -> TonightRoute
    OpenTarget.Calendar -> CalendarRoute
    OpenTarget.Achievements -> AchievementsRoute
    OpenTarget.Nearby -> NearbyRoute
    OpenTarget.AddRestaurant -> RestaurantEditRoute()
    OpenTarget.NewVisit -> VisitPlaceRoute
    is OpenTarget.Restaurant -> RestaurantRoute(target.id)
    is OpenTarget.Outing -> outingRoute(outing)
    // Le nom est nul si le resto a été supprimé : il ne reste alors que la sortie.
    is OpenTarget.OutingPlace -> outing?.place()?.let(::RestaurantRoute) ?: outingRoute(outing)
    is OpenTarget.OutingVisit -> outing?.place()?.let { id ->
        // L'autre membre l'a déjà écrite : la fiche, pour y ajouter sa note, plutôt qu'une visite en double.
        if (visited) RestaurantRoute(id) else VisitEditRoute(id, dateEpochDay = outing.outing.dateEpochDay)
    } ?: outingRoute(outing)
}

/** Le resto de la sortie, si l'une et l'autre existent encore. */
private fun OutingRow.place(): String? = outing.restaurantId.takeIf { outing.deletedAt == null && restaurantName != null }

private fun outingRoute(outing: OutingRow?): Any =
    if (outing == null || outing.outing.deletedAt != null) CalendarRoute else OutingEditRoute(id = outing.outing.id)
