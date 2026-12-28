package app.ajimi

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import app.ajimi.data.local.RestaurantEntity
import app.ajimi.domain.restaurant.Directions

/** Ouvrir une autre appli depuis un widget ou une notification. */
internal object ExternalLink {
    private const val REQUEST_DIRECTIONS = 5

    /** Le resto dans l'appli de cartes ; `null` si on ne sait pas où il est, ou si le téléphone n'a pas d'appli de cartes. */
    fun directions(context: Context, place: RestaurantEntity): PendingIntent? =
        Directions.uri(place.name, place.address, place.latitude, place.longitude, place.sourceUrl)
            ?.let { pending(context, REQUEST_DIRECTIONS, Intent(Intent.ACTION_VIEW, it.toUri())) }

    /** Une autre appli, ou `null` si aucune ne sait ouvrir : le bouton ne ferait rien. */
    fun pending(context: Context, request: Int, intent: Intent): PendingIntent? {
        if (intent.resolveActivity(context.packageManager) == null) return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
