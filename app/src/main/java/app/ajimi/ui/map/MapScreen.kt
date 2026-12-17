package app.ajimi.ui.map

import android.Manifest
import android.content.Context
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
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
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Fond de carte OpenFreeMap : tuiles vectorielles des données OpenStreetMap, sans clé ni compte.
 * Le serveur voit la zone affichée, jamais les restos ni les notes (voir docs/SECURITY.md).
 */
private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val SOURCE = "ajimi-pins"
private const val LAYER = "ajimi-pins-layer"
private const val TRACK_SOURCE = "ajimi-track"
private const val TRACK_LAYER = "ajimi-track-layer"
private const val HERE_SOURCE = "ajimi-here"
private const val HERE_LAYER = "ajimi-here-layer"
private const val KIND = "kind"
private const val ID = "id"

private val TO_TRY_COLOR = Color(0xFFE0892B)
private val TRIED_COLOR = Color(0xFF5B7DB1)
private val LOVED_COLOR = Color(0xFFB7472A)
private val TRACK_COLOR = Color(0xFF6A3FA0)
private val HERE_COLOR = Color(0xFF1E8E5A)

/** À l'échelle d'une ville : la position n'est qu'approximative. */
private const val HERE_ZOOM = 11.0

@Composable
fun MapScreen(onOpen: (String) -> Unit, viewModel: MapViewModel = hiltViewModel()) {
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val current = pins ?: return
    if (current.pins.isEmpty()) {
        // Pas d'épingle : on ne charge pas la carte, donc rien ne part vers le serveur de tuiles.
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.map_empty))
        }
        return
    }
    val trip by viewModel.trip.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val here by viewModel.here.collectAsStateWithLifecycle()
    val locating by viewModel.locating.collectAsStateWithLifecycle()
    val askAtOpening = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.locate(byUser = false)
    }
    val askByButton = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.locate(byUser = true) else viewModel.locationDenied()
    }
    LaunchedEffect(Unit) {
        if (viewModel.hasLocationPermission()) {
            viewModel.locate(byUser = false)
        } else if (viewModel.shouldAskLocation()) {
            askAtOpening.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
    // Beaucoup d'applis enregistrent un GPX sans type reconnu : on laisse tout choisir, la lecture trie.
    val pickTrack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), viewModel::openTrack)
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            PinMap(current, trip, here, onOpen, Modifier.fillMaxSize())
            // En haut : le bas de la carte garde le logo et l'attribution d'OpenStreetMap, qui doivent rester visibles.
            Legend(current, here != null, Modifier.align(Alignment.TopStart).padding(12.dp))
            if (trip == null) {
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
                    TrackButton(status) { pickTrack.launch(arrayOf("*/*")) }
                }
            }
        }
        trip?.let { TripPanel(it, viewModel::setRadius, viewModel::closeTrip, onOpen, Modifier.fillMaxWidth().weight(1f)) }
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
                    trailingContent = { Text(stringResource(R.string.trip_distance, near.distanceKm)) },
                    modifier = Modifier.clickable { onOpen(near.pin.id) },
                )
            }
        }
    }
}

@Composable
private fun PinMap(pins: MapPins, trip: Trip?, here: Here?, onOpen: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val open by rememberUpdatedState(onOpen)
    val view = remember { mapView(context) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var moved by remember { mutableStateOf(false) }
    // Ce qui est déjà cadré : la trace, ou l'ouverture (`Unit`). On ne recadre pas quand un resto change.
    var framed by remember { mutableStateOf<Any?>(null) }

    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        view.getMapAsync { loaded ->
            map = loaded
            loaded.uiSettings.isRotateGesturesEnabled = false
            loaded.uiSettings.isTiltGesturesEnabled = false
            loaded.setStyle(Style.Builder().fromUri(STYLE_URL)) { ready ->
                // Le tracé d'abord : les épingles se dessinent par-dessus.
                ready.addSource(GeoJsonSource(TRACK_SOURCE))
                ready.addLayer(trackLayer())
                ready.addSource(GeoJsonSource(SOURCE))
                ready.addLayer(pinLayer())
                ready.addSource(GeoJsonSource(HERE_SOURCE))
                ready.addLayer(hereLayer())
                style = ready
            }
            loaded.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) moved = true
            }
            loaded.addOnMapClickListener { point ->
                val screen = loaded.projection.toScreenLocation(point)
                val id = loaded.queryRenderedFeatures(screen, LAYER).firstOrNull()?.getStringProperty(ID)
                if (id != null) open(id)
                id != null
            }
        }
        onDispose {
            lifecycle.removeObserver(observer)
            view.onStop()
            view.onDestroy()
        }
    }

    LaunchedEffect(style, trip?.track) {
        style?.getSourceAs<GeoJsonSource>(TRACK_SOURCE)?.setGeoJson(trackFeatures(trip?.track))
    }
    LaunchedEffect(style, pins, trip) {
        val ready = style ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features(trip?.nearby?.map { it.pin } ?: pins.pins))
        val target = trip?.track ?: Unit
        if (framed !== target) {
            // La carte vient de changer de hauteur : on cadre une fois la nouvelle taille connue.
            view.post {
                map?.let {
                    if (trip == null && here != null) {
                        center(it, here)
                    } else {
                        frame(it, trip?.track?.bounds ?: pins.mainZone, view.resources.displayMetrics.density)
                    }
                }
            }
            framed = target
        }
    }
    // La position arrive parfois longtemps après la carte : on ne l'impose pas à qui a déjà bougé la carte.
    LaunchedEffect(style, here) {
        val ready = style ?: return@LaunchedEffect
        val place = here ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(HERE_SOURCE)?.setGeoJson(Point.fromLngLat(place.longitude, place.latitude))
        if (trip == null && (place.asked || !moved)) view.post { map?.let { center(it, place) } }
    }

    AndroidView(factory = { view }, modifier = modifier)
}

private fun mapView(context: Context): MapView {
    MapLibre.getInstance(context)
    return MapView(context).apply { onCreate(Bundle()) }
}

private fun pinLayer() = CircleLayer(LAYER, SOURCE).withProperties(
    PropertyFactory.circleRadius(8f),
    PropertyFactory.circleStrokeWidth(2f),
    PropertyFactory.circleStrokeColor(Color.White.toArgb()),
    PropertyFactory.circleColor(
        Expression.match(
            Expression.get(KIND),
            Expression.color(TRIED_COLOR.toArgb()),
            Expression.stop(PinKind.TO_TRY.name, Expression.color(TO_TRY_COLOR.toArgb())),
            Expression.stop(PinKind.LOVED.name, Expression.color(LOVED_COLOR.toArgb())),
        ),
    ),
)

private fun hereLayer() = CircleLayer(HERE_LAYER, HERE_SOURCE).withProperties(
    PropertyFactory.circleRadius(10f),
    PropertyFactory.circleStrokeWidth(3f),
    PropertyFactory.circleStrokeColor(Color.White.toArgb()),
    PropertyFactory.circleColor(HERE_COLOR.toArgb()),
)

private fun trackLayer() = LineLayer(TRACK_LAYER, TRACK_SOURCE).withProperties(
    PropertyFactory.lineColor(TRACK_COLOR.toArgb()),
    PropertyFactory.lineWidth(4f),
    PropertyFactory.lineOpacity(0.8f),
)

private fun trackFeatures(track: GpxTrack?): FeatureCollection = FeatureCollection.fromFeatures(
    track?.segments.orEmpty().map { segment ->
        Feature.fromGeometry(LineString.fromLngLats(segment.map { Point.fromLngLat(it.longitude, it.latitude) }))
    },
)

private fun features(pins: List<Pin>): FeatureCollection = FeatureCollection.fromFeatures(
    pins.map { pin ->
        Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).apply {
            addStringProperty(ID, pin.id)
            addStringProperty(KIND, pin.kind.name)
        }
    },
)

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

@Composable
private fun Legend(pins: MapPins, located: Boolean, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LegendRow(TO_TRY_COLOR, stringResource(R.string.map_to_try))
            LegendRow(TRIED_COLOR, stringResource(R.string.map_tried))
            LegendRow(LOVED_COLOR, stringResource(R.string.map_loved))
            if (located) LegendRow(HERE_COLOR, stringResource(R.string.map_here))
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
private fun LegendRow(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(12.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
