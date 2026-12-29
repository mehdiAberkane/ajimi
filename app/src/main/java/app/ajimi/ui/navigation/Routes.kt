package app.ajimi.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.graphics.vector.ImageVector
import app.ajimi.R
import kotlinx.serialization.Serializable

/** Tous les restos du carnet, l'écran d'ouverture (AJI-169). */
@Serializable
data object RestaurantsRoute

@Serializable
data object TonightRoute

/** L'agenda des sorties prévues. */
@Serializable
data object CalendarRoute

/** Création ([id] nul, préremplie par [dateEpochDay] et [restaurantId]) ou modification d'une sortie. */
@Serializable
data class OutingEditRoute(val id: String? = null, val dateEpochDay: Long? = null, val restaurantId: String? = null)

/** Les restos à tester autour de moi (AJI-15). */
@Serializable
data object NearbyRoute

/** La carte des restos. */
@Serializable
data object MapRoute

@Serializable
data object SettingsRoute

/** La fiche d'un resto, ouverte sur [visitId] s'il est donné. */
@Serializable
data class RestaurantRoute(val id: String, val visitId: String? = null)

/** Création (id nul) ou modification d'un resto ; [fromShare] : préremplie par un lien partagé. */
@Serializable
data class RestaurantEditRoute(val id: String? = null, val fromShare: Boolean = false)

/** Le carnet de personnes (« avec qui »). */
@Serializable
data object PeopleRoute

/** Les téléphones qui ont accès au carnet en ligne. */
@Serializable
data object DevicesRoute

/** La liste des types de cuisine, à modifier. */
@Serializable
data object CuisinesRoute

/** Les listes thématiques, à renommer ou supprimer (AJI-100). */
@Serializable
data object ThemeListsRoute

/** Les fiches en double, à comparer et fusionner (AJI-57). */
@Serializable
data object DuplicatesRoute

/** Ce qui a été supprimé depuis moins de 30 jours, à restaurer (AJI-155). */
@Serializable
data object TrashRoute

@Serializable
data class PersonRoute(val id: String)

/** L'import des listes enregistrées de Google Maps (export Takeout). */
@Serializable
data object TakeoutImportRoute

/** Les statistiques du carnet. */
@Serializable
data object StatsRoute

/** Toutes les photos du carnet (AJI-159). */
@Serializable
data object MemoriesRoute

/** Les succès du carnet et de ses membres. */
@Serializable
data object AchievementsRoute

/** Création (visitId nul, préremplie par [dateEpochDay]) ou modification d'une visite d'un resto. */
@Serializable
data class VisitEditRoute(val restaurantId: String, val visitId: String? = null, val dateEpochDay: Long? = null)

/** Le resto d'une nouvelle visite, à choisir (AJI-158). */
@Serializable
data object VisitPlaceRoute

/** Les onglets de la barre du bas, dans leur ordre d'affichage. */
enum class TopLevelTab(val route: Any, @param:StringRes val label: Int, val icon: ImageVector) {
    RESTAURANTS(RestaurantsRoute, R.string.tab_restaurants, Icons.AutoMirrored.Outlined.List),
    MAP(MapRoute, R.string.tab_map, MapIcon),
    TONIGHT(TonightRoute, R.string.tab_tonight, Icons.Outlined.Search),
    CALENDAR(CalendarRoute, R.string.tab_calendar, Icons.Outlined.DateRange),
}

/** Création (dishId nul) ou modification d'un plat d'une visite, avec ma note. */
@Serializable
data class DishEditRoute(val visitId: String, val dishId: String? = null)

/** La sauvegarde du carnet : export et restauration. */
@Serializable
data object BackupRoute

/** Palette et mode clair / sombre, propres à ce téléphone. */
@Serializable
data object AppearanceRoute
