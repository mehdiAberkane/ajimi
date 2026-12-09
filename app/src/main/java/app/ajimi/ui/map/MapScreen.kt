package app.ajimi.ui.map

import android.content.Context
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import app.ajimi.domain.map.MapPins
import app.ajimi.domain.map.PinKind
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * Fond de carte OpenFreeMap : tuiles vectorielles des données OpenStreetMap, sans clé ni compte.
 * Le serveur voit la zone affichée, jamais les restos ni les notes (voir docs/SECURITY.md).
 */
private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val SOURCE = "ajimi-pins"
private const val LAYER = "ajimi-pins-layer"
private const val KIND = "kind"
private const val ID = "id"

private val TO_TRY_COLOR = Color(0xFFE0892B)
private val TRIED_COLOR = Color(0xFF5B7DB1)
private val LOVED_COLOR = Color(0xFFB7472A)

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
    Box(Modifier.fillMaxSize()) {
        PinMap(current, onOpen, Modifier.fillMaxSize())
        // En haut : le bas de la carte garde le logo et l'attribution d'OpenStreetMap, qui doivent rester visibles.
        Legend(current, Modifier.align(Alignment.TopStart).padding(12.dp))
    }
}

@Composable
private fun PinMap(pins: MapPins, onOpen: (String) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val open by rememberUpdatedState(onOpen)
    val view = remember { mapView(context) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var framed by remember { mutableStateOf(false) }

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
                ready.addSource(GeoJsonSource(SOURCE))
                ready.addLayer(pinLayer())
                style = ready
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

    LaunchedEffect(style, pins) {
        val ready = style ?: return@LaunchedEffect
        ready.getSourceAs<GeoJsonSource>(SOURCE)?.setGeoJson(features(pins))
        if (!framed) {
            map?.let { frame(it, pins) }
            framed = true
        }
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

private fun features(pins: MapPins): FeatureCollection = FeatureCollection.fromFeatures(
    pins.pins.map { pin ->
        Feature.fromGeometry(Point.fromLngLat(pin.longitude, pin.latitude)).apply {
            addStringProperty(ID, pin.id)
            addStringProperty(KIND, pin.kind.name)
        }
    },
)

private fun frame(map: MapLibreMap, pins: MapPins) {
    val bounds = pins.bounds ?: return
    val update = if (bounds.isPoint) {
        CameraUpdateFactory.newLatLngZoom(LatLng(bounds.north, bounds.east), 14.0)
    } else {
        CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west), 96)
    }
    map.moveCamera(update)
}

@Composable
private fun Legend(pins: MapPins, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LegendRow(TO_TRY_COLOR, stringResource(R.string.map_to_try))
            LegendRow(TRIED_COLOR, stringResource(R.string.map_tried))
            LegendRow(LOVED_COLOR, stringResource(R.string.map_loved))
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
