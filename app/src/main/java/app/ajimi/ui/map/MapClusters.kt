package app.ajimi.ui.map

import android.graphics.PointF
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

/*
 * Les restos proches réunis en un rond avec leur nombre (AJI-170). MapLibre les regroupe lui-même, par distance à l'écran :
 * une ville vue de loin, un quartier de plus près, puis chaque resto.
 */

internal const val CLUSTER_LAYER = "ajimi-clusters-layer"
private const val CLUSTER_COUNT_LAYER = "ajimi-clusters-count-layer"
private const val COUNT = "point_count"

/** Assez large pour qu'une ville ne fasse qu'un rond à l'échelle du pays. */
private const val CLUSTER_RADIUS_DP = 45

/** À partir du niveau suivant, celui d'un quartier, chaque resto a son épingle. */
private const val CLUSTER_MAX_ZOOM = 13

/** Une police des deux fonds de carte : ses chiffres sont déjà chargés pour les noms des lieux. */
private const val MAP_FONT = "Noto Sans Regular"

private val CLUSTER_COLOR = Color(0xFF45424E)
private val CLUSTER_COLOR_ON_DARK = Color(0xFFE9E3F2)

internal fun clusterColor(dark: Boolean): Color = if (dark) CLUSTER_COLOR_ON_DARK else CLUSTER_COLOR

internal fun clusterOptions(): GeoJsonOptions = GeoJsonOptions().withCluster(true)
    .withClusterRadius(CLUSTER_RADIUS_DP)
    .withClusterMaxZoom(CLUSTER_MAX_ZOOM)

/** Une couleur neutre : un groupe mélange « à tester » et « testés ». */
internal fun Style.addClusterLayers(source: String, dark: Boolean) {
    val size = Expression.step(
        Expression.get(COUNT),
        Expression.literal(15f),
        Expression.stop(20, 19f),
        Expression.stop(100, 24f),
        Expression.stop(1000, 30f),
    )
    val text = (if (dark) CLUSTER_COLOR else Color.White).toArgb()
    addLayer(
        CircleLayer(CLUSTER_LAYER, source).withFilter(Expression.has(COUNT)).withProperties(
            PropertyFactory.circleRadius(size),
            PropertyFactory.circleColor(clusterColor(dark).toArgb()),
            PropertyFactory.circleStrokeWidth(2f),
            PropertyFactory.circleStrokeColor(text),
        ),
    )
    addLayer(
        SymbolLayer(CLUSTER_COUNT_LAYER, source).withFilter(Expression.has(COUNT)).withProperties(
            PropertyFactory.textField(Expression.toString(Expression.get(COUNT))),
            PropertyFactory.textFont(arrayOf(MAP_FONT)),
            PropertyFactory.textSize(13f),
            PropertyFactory.textColor(text),
            PropertyFactory.textAllowOverlap(true),
            PropertyFactory.textIgnorePlacement(true),
        ),
    )
}

/** Les épingles seules, hors des groupes. */
internal fun notClustered(): Expression = Expression.not(Expression.has(COUNT))

/** Le groupe sous le doigt, ou le plus proche à [reach] pixels au plus. */
internal fun MapLibreMap.clusterAt(at: PointF, reach: Float): Feature? {
    val around = RectF(at.x - reach, at.y - reach, at.x + reach, at.y + reach)
    return queryRenderedFeatures(at, CLUSTER_LAYER).firstOrNull() ?: queryRenderedFeatures(around, CLUSTER_LAYER).minByOrNull { group ->
        val place = group.geometry() as Point
        val screen = projection.toScreenLocation(LatLng(place.latitude(), place.longitude()))
        kotlin.math.hypot(screen.x - at.x, screen.y - at.y)
    }
}

/** Zoome sur [group] juste assez pour qu'il se sépare. */
internal fun MapLibreMap.open(group: Feature, source: GeoJsonSource) {
    val place = group.geometry() as? Point ?: return
    val zoom = source.getClusterExpansionZoom(group).coerceAtMost(CLUSTER_MAX_ZOOM + 1)
    // Un peu plus loin que la limite : juste dessus, un arrondi laisserait le groupe entier.
    animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(place.latitude(), place.longitude()), zoom + 0.2))
}
