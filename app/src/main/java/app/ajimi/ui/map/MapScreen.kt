package app.ajimi.ui.map

import android.Manifest
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.RectF
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.ajimi.R
import app.ajimi.domain.map.Bounds
import app.ajimi.domain.map.GpxTrack
import app.ajimi.domain.map.MapPins
import app.ajimi.domain.map.Pin
import app.ajimi.domain.map.PinKind
import app.ajimi.domain.map.RoadTrip
import app.ajimi.domain.restaurant.FilterField
import app.ajimi.ui.restaurant.FieldFilter
import app.ajimi.ui.restaurant.FilterSummary
import app.ajimi.ui.restaurant.SearchField
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Fond de carte OpenFreeMap : tuiles vectorielles des données OpenStreetMap, sans clé ni compte.
 * Le serveur voit la zone affichée, jamais les restos ni les notes (voir docs/SECURITY.md).
 */
private const val LIGHT_STYLE = "https://tiles.openfreemap.org/styles/liberty"
private const val DARK_STYLE = "https://tiles.openfreemap.org/styles/dark"
private const val SOURCE = "ajimi-pins"
private const val LAYER = "ajimi-pins-layer"

/** Le long d'une trace, chaque resto garde son épingle : une autre source, sans groupes. */
private const val TRIP_SOURCE = "ajimi-trip-pins"
private const val TRIP_LAYER = "ajimi-trip-pins-layer"
private const val TRACK_SOURCE = "ajimi-track"
private const val TRACK_LAYER = "ajimi-track-layer"
private const val HERE_SOURCE = "ajimi-here"
private const val HERE_LAYER = "ajimi-here-layer"
private const val HERE_IMAGE = "ajimi-here-image"
private const val FOCUS_SOURCE = "ajimi-focus"
private const val FOCUS_LAYER = "ajimi-focus-layer"
private const val FOCUS_PIN_LAYER = "ajimi-focus-pin-layer"
private const val IMAGE = "image"
private const val ID = "id"

private val TRACK_COLOR = Color(0xFF6A3FA0)
private val TRACK_COLOR_ON_DARK = Color(0xFFC3A2F0)
private val FOCUS_COLOR = Color(0xFF1B1B1F)
private val FOCUS_COLOR_ON_DARK = Color(0xFFF4F0EA)

/** Assez près pour voir les rues autour du resto choisi. */
private const val FOCUS_ZOOM = 15.0

/** Autour du doigt : une épingle n'a pas besoin d'être visée au pixel près. */
private const val TOUCH_REACH_DP = 24

/** Deux épingles aussi proches se cachent l'une l'autre. */
private const val STACK_REACH_DP = 8

/** À l'échelle d'une ville : la position n'est qu'approximative. */
private const val HERE_ZOOM = 11.0

private const val LEGEND_MARK_DP = 20

@Composable
fun MapScreen(onOpen: (String) -> Unit, viewModel: MapViewModel = hiltViewModel()) {
    val view by viewModel.view.collectAsStateWithLifecycle()
    val shown = view ?: return
    val current = shown.pins
    if (!shown.anyPin) {
        // Pas d'épingle : on ne charge pas la carte, donc rien ne part vers le serveur de tuiles.
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.map_empty))
        }
        return
    }
    val trip by viewModel.trip.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val here by viewModel.here.collectAsStateWithLifecycle()
    val face by viewModel.face.collectAsStateWithLifecycle()
    val locating by viewModel.locating.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val hits by viewModel.hits.collectAsStateWithLifecycle()
    val focus by viewModel.focus.collectAsStateWithLifecycle()
    // Les résultats se replient dès qu'un resto est choisi, et reviennent si l'on change la recherche.
    var showHits by remember { mutableStateOf(true) }
    val focusManager = LocalFocusManager.current
    val askAtOpening = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.locate(byUser = false)
    }
    val askByButton = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.locate(byUser = true) else viewModel.locationDenied()
    }
    LaunchedEffect(Unit) {
        if (!viewModel.firstOpening()) return@LaunchedEffect
        if (viewModel.hasLocationPermission()) {
            viewModel.locate(byUser = false)
        } else if (viewModel.shouldAskLocation()) {
            askAtOpening.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
    // Beaucoup d'applis enregistrent un GPX sans type reconnu : on laisse tout choisir, la lecture trie.
    val pickTrack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), viewModel::openTrack)
    Column(Modifier.fillMaxSize()) {
        SearchField(query) {
            showHits = true
            viewModel.focus(null)
            viewModel.search(it)
        }
        MapFilterBar(shown, viewModel)
        if (shown.filter.active || query.isNotBlank()) FilterSummary(shown.shown, shown.total, viewModel::clearAll)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            // Un autre filtre ou une autre recherche recadre la carte sur ce qui reste.
            val frameKey = Triple(shown.filter, query, trip?.track)
            val displayed = trip?.nearby?.map { it.pin } ?: current.pins
            // Un resto filtré, hors de la virée ou supprimé n'est plus mis en avant.
            val chosen = focus?.let { hit -> displayed.firstOrNull { it.id == hit.id } }
            var showAll by remember { mutableIntStateOf(0) }
            // Des restos à la même adresse, à départager.
            var stack by remember(displayed) { mutableStateOf<List<Pin>>(emptyList()) }
            PinMap(
                current,
                displayed,
                trip,
                here,
                face,
                focus.takeIf { chosen != null },
                frameKey,
                showAll,
                viewModel.memory,
                { touched ->
                    stack = touched.takeIf { it.size > 1 }.orEmpty()
                    if (stack.isEmpty()) touched.firstOrNull()?.let(viewModel::select) else viewModel.focus(null)
                },
                Modifier.fillMaxSize(),
            )
            // En haut : le bas de la carte garde le logo et l'attribution d'OpenStreetMap, qui doivent rester visibles.
            Legend(current, face.takeIf { here != null }, grouped = trip == null, Modifier.align(Alignment.TopStart).padding(12.dp))
            val found = hits
            if (found != null && showHits) {
                HitList(found, Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp)) { hit ->
                    focusManager.clearFocus()
                    if (hit.onMap) {
                        showHits = false
                        viewModel.focus(hit)
                    } else {
                        onOpen(hit.id)
                    }
                }
            }
            if (stack.isNotEmpty()) {
                StackCard(
                    stack,
                    {
                        stack = emptyList()
                        viewModel.select(it)
                    },
                    { stack = emptyList() },
                    Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 40.dp),
                )
            } else if (chosen != null) {
                // Au-dessus du logo et de l'attribution d'OpenStreetMap, qui doivent rester visibles.
                FocusCard(
                    chosen,
                    { onOpen(chosen.id) },
                    { viewModel.focus(null) },
                    Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 40.dp),
                )
            } else if (trip == null) {
                Column(
                    Modifier.align(Alignment.BottomEnd).padding(12.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LocateButton(
                        locating,
                        {
                            if (viewModel.hasLocationPermission()) {
                                viewModel.locate(byUser = true)
                            } else {
                                askByButton.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                        },
                    )
                    if (displayed.isNotEmpty()) {
                        FilledTonalButton(onClick = { showAll++ }) { Text(stringResource(R.string.map_show_all)) }
                    }
                    TrackButton(status) { pickTrack.launch(arrayOf("*/*")) }
                }
            }
        }
        trip?.let { TripPanel(it, viewModel::setRadius, viewModel::closeTrip, onOpen, Modifier.fillMaxWidth().weight(1f)) }
    }
}

/** « À tester », « Testés », puis un filtre par champ rempli, comme sur les listes. */
@Composable
private fun MapFilterBar(view: MapContent, viewModel: MapViewModel) {
    val filter = view.filter
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = filter.tried == false,
            onClick = { viewModel.showTried(if (filter.tried == false) null else false) },
            label = { Text(stringResource(R.string.map_to_try)) },
        )
        FilterChip(
            selected = filter.tried == true,
            onClick = { viewModel.showTried(if (filter.tried == true) null else true) },
            label = { Text(stringResource(R.string.map_tried_filter)) },
        )
        FilterField.entries.forEach { field ->
            val values = view.options[field].orEmpty()
            val keys = filter.fields.keys(field)
            if (values.isNotEmpty() || keys.isNotEmpty()) {
                FieldFilter(field, values, keys, viewModel::toggleFilter, viewModel::clearFilter)
            }
        }
    }
}

/** Les restos trouvés, sur la carte : un appui centre la carte sur l'un d'eux, ou ouvre la fiche s'il n'a pas de position. */
@Composable
private fun HitList(hits: List<MapHit>, modifier: Modifier, onPick: (MapHit) -> Unit) {
    Card(modifier.fillMaxWidth()) {
        if (hits.isEmpty()) {
            Text(stringResource(R.string.search_none), Modifier.padding(16.dp))
            return@Card
        }
        LazyColumn(Modifier.heightIn(max = 280.dp)) {
            items(hits, key = { it.id }) { hit ->
                val kind = stringResource(if (hit.tried) R.string.map_tried_one else R.string.map_to_try_one)
                ListItem(
                    headlineContent = { Text(hit.name) },
                    supportingContent = {
                        Text(
                            when {
                                !hit.onMap -> stringResource(R.string.map_not_on_map, kind)
                                hit.approximate -> stringResource(R.string.map_hit_approximate, kind)
                                else -> kind
                            },
                        )
                    },
                    modifier = Modifier.clickable { onPick(hit) },
                )
            }
        }
    }
}

/** Le resto choisi, dans la recherche ou sur la carte : un second appui ouvre sa fiche. */
@Composable
private fun FocusCard(pin: Pin, onOpen: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Card(modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(pin.name, style = MaterialTheme.typography.titleMedium)
                if (pin.approximate) {
                    Text(
                        stringResource(R.string.map_focus_approximate),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onOpen) { Text(stringResource(R.string.map_open)) }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.trip_close)) }
        }
    }
}

/** Les restos d'une même adresse : un appui en choisit un. */
@Composable
private fun StackCard(pins: List<Pin>, onPick: (Pin) -> Unit, onClose: () -> Unit, modifier: Modifier) {
    Card(modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.map_stack, pins.size, pins.size),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.trip_close)) }
        }
        LazyColumn(Modifier.heightIn(max = 240.dp)) {
            items(pins, key = { it.id }) { pin ->
                ListItem(
                    headlineContent = { Text(pin.name) },
                    supportingContent = {
                        Text(stringResource(if (pin.kind == PinKind.TO_TRY) R.string.map_to_try_one else R.string.map_tried_one))
                    },
                    modifier = Modifier.clickable { onPick(pin) },
                )
            }
        }
    }
}

@Composable
private fun LocateButton(status: LocateStatus, onClick: () -> Unit) {
    if (status == LocateStatus.UNAVAILABLE) MapError(R.string.location_unavailable)
    FilledTonalButton(onClick = onClick, enabled = status != LocateStatus.LOCATING) {
        Text(stringResource(if (status == LocateStatus.LOCATING) R.string.map_locating else R.string.map_locate))
    }
}

@Composable
private fun TrackButton(status: TrackStatus, onClick: () -> Unit) {
    if (status == TrackStatus.UNREADABLE) MapError(R.string.trip_unreadable)
    FilledTonalButton(onClick = onClick, enabled = status != TrackStatus.READING) {
        Text(stringResource(if (status == TrackStatus.READING) R.string.trip_reading else R.string.trip_open))
    }
}

@Composable
private fun MapError(@StringRes message: Int) {
    Card(Modifier.widthIn(max = 200.dp)) {
        Text(
            stringResource(message),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(8.dp),
        )
    }
}

/** Sous la carte : le rayon, puis les restos le long du tracé, du plus proche au plus éloigné. */
@Composable
private fun TripPanel(trip: Trip, onRadius: (Int) -> Unit, onClose: () -> Unit, onOpen: (String) -> Unit, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (trip.nearby.isEmpty()) {
                    stringResource(R.string.trip_none)
                } else {
                    pluralStringResource(R.plurals.trip_found, trip.nearby.size, trip.nearby.size)
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) { Text(stringResource(R.string.trip_close)) }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoadTrip.RADII_KM.forEach { km ->
                FilterChip(
                    selected = km == trip.radiusKm,
                    onClick = { onRadius(km) },
                    label = { Text(stringResource(R.string.trip_radius, km)) },
                )
            }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(trip.nearby, key = { it.pin.id }) { near ->
                ListItem(
                    headlineContent = { Text(near.pin.name) },
                    supportingContent = near.pin.tags.takeIf { it.isNotEmpty() }?.let { tags -> { Text(tags.joinToString(" · ")) } },
                    trailingContent = {
                        val distance = if (near.pin.approximate) R.string.trip_distance_approximate else R.string.trip_distance
                        Text(stringResource(distance, near.distanceKm))
                    },
                    modifier = Modifier.clickable { onOpen(near.pin.id) },
                )
            }
        }
    }
}

@Composable
private fun PinMap(
    pins: MapPins,
    displayed: List<Pin>,
    trip: Trip?,
    here: Here?,
    face: MapFace,
    focus: MapHit?,
    frameKey: Any,
    /** Augmente à chaque appui sur « Tout voir ». */
    showAll: Int,
    memory: MapMemory,
    /** Les épingles touchées : plusieurs quand elles se cachent l'une l'autre ; aucune ailleurs sur la carte. */
    onSelect: (List<Pin>) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    // Le thème de l'app, qui peut différer de celui du téléphone.
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val select by rememberUpdatedState(onSelect)
    val touchable by rememberUpdatedState(displayed)
    val lastFrame by rememberUpdatedState(frameKey)
    val view = remember { mapView(context, memory.camera) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }

    DisposableEffect(lifecycle, view) {
        var started = false
        var resumed = false
        fun pause() {
            if (resumed) view.onPause()
            resumed = false
        }
        fun stop() {
            pause()
            if (started) view.onStop()
            started = false
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    view.onStart()
                    started = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    view.onResume()
                    resumed = true
                }
                Lifecycle.Event.ON_PAUSE -> pause()
                Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        val lowMemory = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Remplacé par onTrimMemory, que MapLibre n'écoute pas")
            override fun onLowMemory() = view.onLowMemory()
        }
        context.registerComponentCallbacks(lowMemory)
        lifecycle.addObserver(observer)
        view.getMapAsync { loaded ->
            map = loaded
            loaded.uiSettings.isRotateGesturesEnabled = false
            loaded.uiSettings.isTiltGesturesEnabled = false
            loaded.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) memory.moved = true
            }
            loaded.addOnMapClickListener { point ->
                val screen = loaded.projection.toScreenLocation(point)
                val density = view.resources.displayMetrics.density
                val reach = TOUCH_REACH_DP * density
                val around = RectF(screen.x - reach, screen.y - reach, screen.x + reach, screen.y + reach)
                // Seulement les épingles dessinées : celles d'un groupe n'ont pas à répondre à sa place.
                val drawn = loaded.queryRenderedFeatures(around, LAYER, TRIP_LAYER).mapNotNullTo(HashSet()) { it.getStringProperty(ID) }
                val onScreen = touchable.filter { it.id in drawn }.map { pin ->
                    val at = loaded.projection.toScreenLocation(LatLng(pin.latitude, pin.longitude))
                    PinOnScreen(pin.id, at.x, at.y)
                }
                val id = nearestPin(onScreen, screen.x, screen.y, reach)
                val group = if (id == null) loaded.clusterAt(screen, reach) else loaded.clusterAt(screen, 0f)
                val source = loaded.style?.getSourceAs<GeoJsonSource>(SOURCE)
                if (group != null && source != null) {
                    memory.moved = true
                    loaded.open(group, source)
                    return@addOnMapClickListener true
                }
                val stacked = id?.let { stackedPins(onScreen, it, STACK_REACH_DP * density) }.orEmpty().toSet()
                select(touchable.filter { it.id in stacked })
                id != null
            }
        }
        onDispose {
            lifecycle.removeObserver(observer)
            context.unregisterComponentCallbacks(lowMemory)
            if (memory.framed != null) {
                memory.framed = lastFrame
                map?.cameraPosition?.let { at ->
                    at.target?.let { memory.camera = MapCamera(it.latitude, it.longitude, at.zoom, at.padding?.toList().orEmpty()) }
                }
            }
            stop()
            view.onDestroy()
        }
    }

    // Au premier affichage, puis si le thème change : l'ancien style emporte ses épingles, elles sont remises ensuite.
    LaunchedEffect(map, dark) {
        val loaded = map ?: return@LaunchedEffect
        style = null
        loaded.setStyle(Style.Builder().fromUri(if (dark) DARK_STYLE else LIGHT_STYLE)) { ready ->
            PinKind.entries.forEach { kind ->
                for (approximate in listOf(false, true)) ready.addImage(pinImage(kind, approximate), pinBitmap(context, kind, approximate))
            }
            // Le tracé d'abord : les épingles se dessinent par-dessus.
            ready.addSource(GeoJsonSource(TRACK_SOURCE))
            ready.addLayer(trackLayer(dark))
            ready.addSource(GeoJsonSource(SOURCE, clusterOptions()))
            ready.addLayer(pinLayer(LAYER, SOURCE).withFilter(notClustered()))
            ready.addClusterLayers(SOURCE, dark)
            ready.addSource(GeoJsonSource(TRIP_SOURCE))
            ready.addLayer(pinLayer(TRIP_LAYER, TRIP_SOURCE))
            ready.addSource(GeoJsonSource(HERE_SOURCE))
            ready.addLayer(hereLayer())
            ready.addSource(GeoJsonSource(FOCUS_SOURCE))
            ready.addLayer(focusLayer(dark))
            // Le resto choisi se voit même quand sa position est dans un groupe.
            ready.addLayer(pinLayer(FOCUS_PIN_LAYER, FOCUS_SOURCE))
            style = ready
        }
    }
    LaunchedEffect(style, trip?.track) {
        style.usable()?.getSourceAs<GeoJsonSource>(TRACK_SOURCE)?.setGeoJson(trackFeatures(trip?.track))
    }
    LaunchedEffect(style, displayed, trip) {
        val ready = style.usable() ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features(if (trip == null) displayed else emptyList()))
        ready.getSourceAs<GeoJsonSource>(TRIP_SOURCE)?.setGeoJson(features(if (trip == null) emptyList() else displayed))
        if (memory.framed != frameKey) {
            val first = memory.framed == null
            // La carte vient de changer de hauteur : on cadre une fois la nouvelle taille connue.
            view.post {
                map?.let {
                    if (first && trip == null && here != null) {
                        center(it, here)
                    } else {
                        frame(it, trip?.track?.bounds ?: pins.mainZone, view.resources.displayMetrics.density)
                    }
                }
            }
            memory.framed = frameKey
        }
    }
    LaunchedEffect(style, showAll) {
        if (style == null || showAll == 0) return@LaunchedEffect
        memory.moved = true
        map?.let { frame(it, Bounds.of(displayed), view.resources.displayMetrics.density) }
    }
    LaunchedEffect(style, focus, displayed) {
        val ready = style.usable() ?: return@LaunchedEffect
        val pin = focus?.let { chosen -> displayed.firstOrNull { it.id == chosen.id } }
        ready.getSourceAs<GeoJsonSource>(FOCUS_SOURCE)?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(pin?.let(::feature))))
        // Déjà centrée dessus, ou touchée sur la carte : on ne bouge pas.
        if (pin != null && memory.focused != focus) {
            memory.focused = focus
            view.post {
                map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(pin.latitude, pin.longitude), FOCUS_ZOOM))
            }
        }
    }
    LaunchedEffect(style, face) {
        style.usable()?.addImage(HERE_IMAGE, faceBitmap(context, face))
    }
    // La position arrive parfois longtemps après la carte : on ne l'impose pas à qui a déjà bougé la carte.
    LaunchedEffect(style, here) {
        val ready = style.usable() ?: return@LaunchedEffect
        val place = here ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(HERE_SOURCE)?.setGeoJson(Point.fromLngLat(place.longitude, place.latitude))
        if (memory.centered === place) return@LaunchedEffect
        memory.centered = place
        if (trip == null && (place.asked || !memory.moved)) view.post { map?.let { center(it, place) } }
    }

    AndroidView(factory = { view }, modifier = modifier)
}

/**
 * Un style remplacé (le thème vient de changer) lève une erreur dès qu'on le touche : on attend le suivant, qui relance
 * tous les effets.
 */
private fun Style?.usable(): Style? = this?.takeIf { it.isFullyLoaded }

/** La carte, déjà placée là où on l'a laissée : aucune autre zone n'est demandée au serveur de tuiles. */
private fun mapView(context: Context, camera: MapCamera?): MapView {
    MapLibre.getInstance(context)
    val options = MapLibreMapOptions.createFromAttributes(context)
    if (camera != null) {
        val position = CameraPosition.Builder().target(LatLng(camera.latitude, camera.longitude)).zoom(camera.zoom)
        if (camera.padding.isNotEmpty()) position.padding(camera.padding.toDoubleArray())
        options.camera(position.build())
    }
    return MapView(context, options).apply { onCreate(Bundle()) }
}

/** Toutes visibles, même serrées : MapLibre cacherait sinon celles qui se touchent. */
private fun pinLayer(layer: String, source: String) = SymbolLayer(layer, source).withProperties(
    PropertyFactory.iconImage(Expression.get(IMAGE)),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true),
)

private fun focusLayer(dark: Boolean) = CircleLayer(FOCUS_LAYER, FOCUS_SOURCE).withProperties(
    PropertyFactory.circleRadius(16f),
    PropertyFactory.circleStrokeWidth(4f),
    PropertyFactory.circleStrokeColor((if (dark) FOCUS_COLOR_ON_DARK else FOCUS_COLOR).toArgb()),
    PropertyFactory.circleOpacity(0f),
)

private fun hereLayer() = SymbolLayer(HERE_LAYER, HERE_SOURCE).withProperties(
    PropertyFactory.iconImage(HERE_IMAGE),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true),
)

private fun trackLayer(dark: Boolean) = LineLayer(TRACK_LAYER, TRACK_SOURCE).withProperties(
    PropertyFactory.lineColor((if (dark) TRACK_COLOR_ON_DARK else TRACK_COLOR).toArgb()),
    PropertyFactory.lineWidth(4f),
    PropertyFactory.lineOpacity(0.8f),
)

private fun trackFeatures(track: GpxTrack?): FeatureCollection = FeatureCollection.fromFeatures(
    track?.segments.orEmpty().map { segment ->
        Feature.fromGeometry(LineString.fromLngLats(segment.map { Point.fromLngLat(it.longitude, it.latitude) }))
    },
)

private fun features(pins: List<Pin>): FeatureCollection = FeatureCollection.fromFeatures(pins.map(::feature))

private fun feature(pin: Pin): Feature = Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).apply {
    addStringProperty(ID, pin.id)
    addStringProperty(IMAGE, pinImage(pin.kind, pin.approximate))
}

private fun center(map: MapLibreMap, here: Here) {
    map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(here.latitude, here.longitude), HERE_ZOOM))
}

private fun frame(map: MapLibreMap, bounds: Bounds?, density: Float) {
    if (bounds == null) return
    val update = if (bounds.isPoint) {
        CameraUpdateFactory.newLatLngZoom(LatLng(bounds.north, bounds.east), 14.0)
    } else {
        // En haut, la place de la légende ; en bas, celle de l'attribution et du bouton.
        val side = (36 * density).toInt()
        CameraUpdateFactory.newLatLngBounds(
            LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west),
            side,
            (112 * density).toInt(),
            side,
            (56 * density).toInt(),
        )
    }
    map.moveCamera(update)
}

/** [face] : l'icône de sa position, ou `null` tant qu'elle n'est pas connue. */
@Composable
private fun Legend(pins: MapPins, face: MapFace?, grouped: Boolean, modifier: Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Card(modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PinLegendRow(PinKind.TO_TRY, stringResource(R.string.map_to_try))
            PinLegendRow(PinKind.TRIED, stringResource(R.string.map_tried))
            PinLegendRow(PinKind.LOVED, stringResource(R.string.map_loved))
            if (grouped) LegendRow(clusterColor(dark), stringResource(R.string.map_group))
            if (face != null) LegendRow(stringResource(R.string.map_here)) { MapFaceIcon(face, LEGEND_MARK_DP.dp) }
            if (pins.pins.any { it.approximate }) {
                LegendRow(MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.map_approximate), ring = true)
            }
            if (pins.withoutPosition > 0) {
                Text(
                    pluralStringResource(R.plurals.map_without_position, pins.withoutPosition, pins.withoutPosition),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String, ring: Boolean = false) = LegendRow(label) {
    val dot = Modifier.size(12.dp)
    Box(if (ring) dot.border(2.dp, color, CircleShape) else dot.background(color, CircleShape))
}

@Composable
private fun PinLegendRow(kind: PinKind, label: String) = LegendRow(label) {
    Canvas(Modifier.size(12.dp)) { drawPath(pinPath(kind, size.width / 2, size.width / 2).asComposePath(), kind.color) }
}

/** Les libellés restent alignés, quelle que soit la taille du dessin. */
@Composable
private fun LegendRow(label: String, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(LEGEND_MARK_DP.dp), contentAlignment = Alignment.Center) { mark() }
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
