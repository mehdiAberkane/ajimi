package app.ajimi.data.places

import java.io.IOException

/** Le bloc « Selon Google » d'une fiche (AJI-106), gardé en mémoire le temps de l'écran seulement. */
sealed interface GoogleInfo {
    /** Pas de Place ID, ou pas de clé : rien à montrer. */
    data object Hidden : GoogleInfo
    data object Loading : GoogleInfo
    data class Loaded(val info: PlaceInfo) : GoogleInfo

    /** Le lieu n'existe plus chez Google. */
    data object Gone : GoogleInfo
    data class Failed(val reason: GoogleInfoProblem) : GoogleInfo
}

enum class GoogleInfoProblem { OFFLINE, QUOTA, KEY }

class GooglePlaceLoader(private val places: GooglePlaces, private val key: suspend () -> String?) {
    suspend fun load(placeId: String): GoogleInfo {
        if (placeId.isEmpty()) return GoogleInfo.Hidden
        val apiKey = key() ?: return GoogleInfo.Hidden
        return try {
            places.details(apiKey, placeId)?.let(GoogleInfo::Loaded) ?: GoogleInfo.Gone
        } catch (e: PlacesRefusedException) {
            GoogleInfo.Failed(if (e.reason == PlacesRefusal.QUOTA) GoogleInfoProblem.QUOTA else GoogleInfoProblem.KEY)
        } catch (_: IllegalArgumentException) {
            // Un Place ID reçu d'un autre téléphone, abîmé : il ne part pas chez Google.
            GoogleInfo.Gone
        } catch (_: IOException) {
            GoogleInfo.Failed(GoogleInfoProblem.OFFLINE)
        }
    }
}
