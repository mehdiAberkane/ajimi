package app.ajimi.ui.navigation

import app.ajimi.data.OpenTarget
import app.ajimi.data.local.OutingRow

/**
 * L'écran où mène une notification ou le widget. [outing] est la sortie visée, telle qu'elle est
 * maintenant : elle a pu changer de resto ou être supprimée depuis la notification.
 */
internal fun openRoute(target: OpenTarget, outing: OutingRow?): Any = when (target) {
    OpenTarget.Tonight -> TonightRoute
    OpenTarget.Calendar -> CalendarRoute
    OpenTarget.Achievements -> AchievementsRoute
    is OpenTarget.Restaurant -> RestaurantRoute(target.id)
    is OpenTarget.Outing -> outingRoute(outing)
    // Le nom est nul si le resto a été supprimé : il ne reste alors que la sortie.
    is OpenTarget.OutingPlace ->
        outing
            ?.takeIf { it.outing.deletedAt == null && it.restaurantName != null }
            ?.let { RestaurantRoute(it.outing.restaurantId) }
            ?: outingRoute(outing)
}

private fun outingRoute(outing: OutingRow?): Any =
    if (outing == null || outing.outing.deletedAt != null) CalendarRoute else OutingEditRoute(id = outing.outing.id)
