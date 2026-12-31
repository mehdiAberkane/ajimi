package app.ajimi.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.ajimi.R
import app.ajimi.ui.achievement.AchievementsScreen
import app.ajimi.ui.appearance.AppearanceScreen
import app.ajimi.ui.backup.BackupScreen
import app.ajimi.ui.components.UndoSnackbar
import app.ajimi.ui.cuisine.CuisinesScreen
import app.ajimi.ui.duplicate.DuplicatesScreen
import app.ajimi.ui.lists.ThemeListsScreen
import app.ajimi.ui.map.MapScreen
import app.ajimi.ui.memories.MemoriesScreen
import app.ajimi.ui.navigation.AchievementsRoute
import app.ajimi.ui.navigation.AppearanceRoute
import app.ajimi.ui.navigation.BackupRoute
import app.ajimi.ui.navigation.CalendarRoute
import app.ajimi.ui.navigation.CuisinesRoute
import app.ajimi.ui.navigation.DevicesRoute
import app.ajimi.ui.navigation.DishEditRoute
import app.ajimi.ui.navigation.DuplicatesRoute
import app.ajimi.ui.navigation.MapRoute
import app.ajimi.ui.navigation.MemoriesRoute
import app.ajimi.ui.navigation.NearbyRoute
import app.ajimi.ui.navigation.OutingEditRoute
import app.ajimi.ui.navigation.PeopleRoute
import app.ajimi.ui.navigation.PersonRoute
import app.ajimi.ui.navigation.RestaurantEditRoute
import app.ajimi.ui.navigation.RestaurantRoute
import app.ajimi.ui.navigation.RestaurantsRoute
import app.ajimi.ui.navigation.SettingsRoute
import app.ajimi.ui.navigation.StatsRoute
import app.ajimi.ui.navigation.TakeoutImportRoute
import app.ajimi.ui.navigation.ThemeListsRoute
import app.ajimi.ui.navigation.TonightRoute
import app.ajimi.ui.navigation.TopLevelTab
import app.ajimi.ui.navigation.TrashRoute
import app.ajimi.ui.navigation.VisitEditRoute
import app.ajimi.ui.navigation.VisitPlaceRoute
import app.ajimi.ui.nearby.NearbyScreen
import app.ajimi.ui.notebook.DevicesScreen
import app.ajimi.ui.outing.CalendarScreen
import app.ajimi.ui.outing.OutingEditScreen
import app.ajimi.ui.person.PeopleScreen
import app.ajimi.ui.person.PersonScreen
import app.ajimi.ui.restaurant.DishEditScreen
import app.ajimi.ui.restaurant.RestaurantDetailScreen
import app.ajimi.ui.restaurant.RestaurantEditScreen
import app.ajimi.ui.restaurant.RestaurantListScreen
import app.ajimi.ui.restaurant.VisitEditScreen
import app.ajimi.ui.screens.SettingsScreen
import app.ajimi.ui.screens.UpdateBanner
import app.ajimi.ui.stats.StatsScreen
import app.ajimi.ui.takeout.TakeoutImportScreen
import app.ajimi.ui.tonight.TonightScreen
import app.ajimi.ui.trash.TrashScreen
import app.ajimi.ui.visit.VisitPlaceScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AjimiAppRoot(shareViewModel: ShareViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val sharedPlace by shareViewModel.place.collectAsStateWithLifecycle()
    LaunchedEffect(sharedPlace) {
        if (sharedPlace != null) navController.navigate(RestaurantEditRoute(fromShare = true)) { launchSingleTop = true }
    }
    val openTarget by shareViewModel.openTarget.collectAsStateWithLifecycle()
    LaunchedEffect(openTarget) {
        val route = shareViewModel.routeFor(openTarget ?: return@LaunchedEffect)
        val tab = TopLevelTab.entries.firstOrNull { it.route == route }
        when {
            tab != null -> navController.navigateToTab(tab)
            // Pas launchSingleTop : il garderait l'écran du resto déjà ouvert, avec ses données.
            !navController.isShowing(route) -> {
                // La fiche dessous : une fois la visite enregistrée, on y ajoute plats et photos.
                val place = (route as? VisitEditRoute)?.let { RestaurantRoute(it.restaurantId) }
                if (place != null && !navController.isShowing(place)) navController.navigate(place)
                navController.navigate(route)
            }
        }
        shareViewModel.consumeOpenTarget()
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val currentTab = TopLevelTab.entries.firstOrNull { destination.isOn(it) }
    val title = when {
        destination.has(SettingsRoute::class) -> R.string.settings
        destination.has(RestaurantRoute::class) -> R.string.restaurant_title
        destination.has(RestaurantEditRoute::class) -> R.string.restaurant_edit_title
        destination.has(VisitEditRoute::class) -> R.string.visit_title
        destination.has(VisitPlaceRoute::class) -> R.string.shortcut_new_visit
        destination.has(PeopleRoute::class) -> R.string.people_title
        destination.has(CuisinesRoute::class) -> R.string.cuisines_title
        destination.has(ThemeListsRoute::class) -> R.string.lists_title
        destination.has(DuplicatesRoute::class) -> R.string.duplicates_title
        destination.has(TrashRoute::class) -> R.string.trash_title
        destination.has(DevicesRoute::class) -> R.string.devices_title
        destination.has(TakeoutImportRoute::class) -> R.string.takeout_title
        destination.has(MemoriesRoute::class) -> R.string.memories_title
        destination.has(StatsRoute::class) -> R.string.stats_title
        destination.has(NearbyRoute::class) -> R.string.nearby_title
        destination.has(AchievementsRoute::class) -> R.string.achievements_title
        destination.has(BackupRoute::class) -> R.string.backup_title
        destination.has(AppearanceRoute::class) -> R.string.appearance_title
        destination.has(DishEditRoute::class) -> R.string.dish_title
        destination.has(OutingEditRoute::class) -> R.string.outing_title
        destination.has(PersonRoute::class) -> R.string.person_title
        else -> R.string.app_name
    }

    Scaffold(
        topBar = {
            Column {
                CenterAlignedTopAppBar(
                    title = { Text(stringResource(title)) },
                    navigationIcon = {
                        if (currentTab == null) {
                            // Comme le retour du téléphone : un formulaire peut demander avant de perdre la saisie (AJI-129).
                            IconButton(onClick = {
                                // Pas pendant le passage d'un écran à l'autre : un second appui fermerait aussi le suivant.
                                val shown = backStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED
                                if (shown && navController.previousBackStackEntry != null) back?.onBackPressed()
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                    actions = {
                        if (currentTab != null) {
                            IconButton(onClick = { navController.navigate(SettingsRoute) { launchSingleTop = true } }) {
                                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings))
                            }
                        }
                        // Ici et pas dans la fiche, où il descendait avec le contenu (AJI-174).
                        if (destination.has(RestaurantRoute::class)) {
                            IconButton(onClick = {
                                backStackEntry?.let { navController.go(it, RestaurantEditRoute(it.toRoute<RestaurantRoute>().id)) }
                            }) {
                                Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.restaurant_edit))
                            }
                        }
                    },
                )
                UpdateBanner(visible = currentTab != null)
            }
        },
        bottomBar = {
            if (currentTab != null) {
                NavigationBar {
                    TopLevelTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == currentTab,
                            onClick = { navController.navigateToTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
        snackbarHost = { UndoSnackbar() },
        floatingActionButton = {
            if (currentTab == TopLevelTab.RESTAURANTS) {
                FloatingActionButton(onClick = { navController.go(backStackEntry, RestaurantEditRoute()) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.restaurant_add))
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = RestaurantsRoute,
            // Les marges du cadre sont consommées, pour que le clavier ne les ajoute pas une seconde fois.
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            // Chaque écran ouvre et ferme en son nom : un second appui, quand il n'est plus devant, est ignoré (AJI-130).
            fun NavBackStackEntry.go(route: Any) = navController.go(this, route)
            fun NavBackStackEntry.leave() = navController.leave(this)
            fun NavBackStackEntry.openRestaurant(id: String) = go(RestaurantRoute(id))
            composable<RestaurantsRoute> { entry ->
                RestaurantListScreen(onOpen = entry::openRestaurant, onNearby = { entry.go(NearbyRoute) })
            }
            composable<NearbyRoute> { entry -> NearbyScreen(onOpen = entry::openRestaurant) }
            composable<TonightRoute> { entry -> TonightScreen(onOpen = entry::openRestaurant) }
            composable<MapRoute> { entry -> MapScreen(onOpen = entry::openRestaurant) }
            composable<CalendarRoute> { entry ->
                CalendarScreen(
                    onPlan = { day -> entry.go(OutingEditRoute(dateEpochDay = day)) },
                    onOpen = { id -> entry.go(OutingEditRoute(id = id)) },
                )
            }
            composable<OutingEditRoute> { entry -> OutingEditScreen(onDone = entry::leave) }
            composable<SettingsRoute> { entry ->
                SettingsScreen(
                    onPeople = { entry.go(PeopleRoute) },
                    onCuisines = { entry.go(CuisinesRoute) },
                    onLists = { entry.go(ThemeListsRoute) },
                    onDuplicates = { entry.go(DuplicatesRoute) },
                    onTrash = { entry.go(TrashRoute) },
                    onImport = { entry.go(TakeoutImportRoute) },
                    onMemories = { entry.go(MemoriesRoute) },
                    onStats = { entry.go(StatsRoute) },
                    onAchievements = { entry.go(AchievementsRoute) },
                    onBackup = { entry.go(BackupRoute) },
                    onDevices = { entry.go(DevicesRoute) },
                    onAppearance = { entry.go(AppearanceRoute) },
                )
            }
            composable<AchievementsRoute> { AchievementsScreen() }
            composable<MemoriesRoute> { entry ->
                MemoriesScreen(onOpen = { id, visitId -> entry.go(RestaurantRoute(id, visitId)) })
            }
            composable<StatsRoute> { entry -> StatsScreen(onOpen = entry::openRestaurant) }
            composable<TakeoutImportRoute> { entry ->
                TakeoutImportScreen(onDuplicates = { entry.go(DuplicatesRoute) })
            }
            composable<DuplicatesRoute> { entry -> DuplicatesScreen(onOpen = entry::openRestaurant) }
            composable<TrashRoute> { TrashScreen() }
            composable<BackupRoute> { BackupScreen() }
            composable<AppearanceRoute> { AppearanceScreen() }
            composable<CuisinesRoute> { CuisinesScreen() }
            composable<ThemeListsRoute> { ThemeListsScreen() }
            composable<DevicesRoute> { DevicesScreen() }
            composable<PeopleRoute> { entry -> PeopleScreen(onOpen = { id -> entry.go(PersonRoute(id)) }) }
            composable<PersonRoute> { entry -> PersonScreen(onOpenRestaurant = entry::openRestaurant, onGone = entry::leave) }
            composable<RestaurantRoute> { entry ->
                RestaurantDetailScreen(
                    onAddVisit = { id -> entry.go(VisitEditRoute(id)) },
                    onEditVisit = { id, visitId -> entry.go(VisitEditRoute(id, visitId)) },
                    onDish = { visitId, dishId -> entry.go(DishEditRoute(visitId, dishId)) },
                    onPlan = { id -> entry.go(OutingEditRoute(restaurantId = id)) },
                    onGone = entry::leave,
                )
            }
            composable<DishEditRoute> { entry -> DishEditScreen(onDone = entry::leave) }
            composable<VisitEditRoute> { entry -> VisitEditScreen(onSaved = entry::leave) }
            composable<VisitPlaceRoute> { entry ->
                VisitPlaceScreen(
                    onPick = { id ->
                        // La fiche dessous : une fois la visite enregistrée, on y ajoute plats et photos.
                        if (entry.leave()) {
                            navController.navigate(RestaurantRoute(id))
                            navController.navigate(VisitEditRoute(id))
                        }
                    },
                    onAdd = { if (entry.leave()) navController.navigate(RestaurantEditRoute()) },
                )
            }
            composable<RestaurantEditRoute> { entry ->
                val editing = entry.toRoute<RestaurantEditRoute>().id != null
                RestaurantEditScreen(
                    onOpen = entry::openRestaurant,
                    onLeave = entry::leave,
                    onSaved = { id ->
                        // Après une création, on arrive sur la fiche ; après une modification, on y revient.
                        if (entry.leave() && !editing) navController.navigate(RestaurantRoute(id))
                    },
                )
            }
        }
    }
}

/** Ouvre [route] depuis l'écran [from], s'il est au premier plan : deux appuis rapprochés n'ouvrent qu'un écran. */
private fun NavHostController.go(from: NavBackStackEntry?, route: Any) {
    if (from?.lifecycle?.currentState == Lifecycle.State.RESUMED) navigate(route)
}

/**
 * Ferme l'écran [entry], s'il est encore le dernier ouvert : le fermer deux fois fermerait aussi celui d'avant. Même avec
 * l'app en arrière-plan, pour ne pas y retrouver un formulaire déjà enregistré.
 * @return faux s'il était déjà fermé.
 */
private fun NavHostController.leave(entry: NavBackStackEntry): Boolean = currentBackStackEntry?.id == entry.id && popBackStack()

/** Cet écran, avec les mêmes données : déjà devant. */
private fun NavHostController.isShowing(route: Any): Boolean {
    val entry = currentBackStackEntry ?: return false
    return when {
        entry.destination.has(RestaurantRoute::class) -> entry.toRoute<RestaurantRoute>() == route
        entry.destination.has(AchievementsRoute::class) -> route == AchievementsRoute
        entry.destination.has(NearbyRoute::class) -> route == NearbyRoute
        entry.destination.has(VisitPlaceRoute::class) -> route == VisitPlaceRoute
        entry.destination.has(RestaurantEditRoute::class) -> entry.toRoute<RestaurantEditRoute>() == route
        entry.destination.has(OutingEditRoute::class) -> entry.toRoute<OutingEditRoute>() == route
        else -> false
    }
}

private fun NavDestination?.has(route: kotlin.reflect.KClass<*>): Boolean = this?.hierarchy?.any { it.hasRoute(route) } == true

private fun NavDestination?.isOn(tab: TopLevelTab): Boolean = this?.hierarchy?.any { it.hasRoute(tab.route::class) } == true

/** Un seul exemplaire de chaque onglet dans la pile, et chacun garde son état quand on en change. */
private fun NavHostController.navigateToTab(tab: TopLevelTab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
