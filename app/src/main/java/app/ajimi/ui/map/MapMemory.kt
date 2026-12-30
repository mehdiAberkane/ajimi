package app.ajimi.ui.map

import kotlin.math.hypot

/**
 * Où regarde la carte. [padding] : les marges du dernier cadrage, que MapLibre garde ; sans elles, le centre se décale à
 * chaque retour.
 */
data class MapCamera(val latitude: Double, val longitude: Double, val zoom: Double, val padding: List<Double>)

/**
 * Ce que la carte retient quand on la quitte (AJI-135) : MapLibre est détruit avec l'écran, mais on la retrouve au même
 * endroit. Gardé par le ViewModel, en mémoire seulement : la zone regardée dit où l'on est.
 */
class MapMemory {
    /** `null` tant que la carte n'a jamais été cadrée. */
    var camera: MapCamera? = null

    /** Ce qui est déjà cadré : la trace et les filtres. On ne recadre pas quand un resto change. */
    var framed: Any? = null

    /** La carte a été bougée à la main : une position qui arrive ensuite ne la déplace plus. */
    var moved = false

    /** La position et le resto sur lesquels la carte s'est déjà centrée. */
    var centered: Here? = null
    var focused: MapHit? = null
}

/** Une épingle à l'écran, en pixels. */
internal data class PinOnScreen(val id: String, val x: Float, val y: Float)

/** L'épingle la plus proche du doigt, dans un carré de [reach] pixels de chaque côté ; `null` s'il n'y en a pas. */
internal fun nearestPin(pins: List<PinOnScreen>, x: Float, y: Float, reach: Float): String? = pins
    .filter { it.x in x - reach..x + reach && it.y in y - reach..y + reach }
    .minByOrNull { hypot(it.x - x, it.y - y) }?.id

/** Les épingles posées sur [id], à [reach] pixels au plus, elle comprise : la même adresse, qu'aucun zoom ne sépare (AJI-170). */
internal fun stackedPins(pins: List<PinOnScreen>, id: String, reach: Float): List<String> {
    val top = pins.firstOrNull { it.id == id } ?: return emptyList()
    return pins.filter { hypot(it.x - top.x, it.y - top.y) <= reach }.map { it.id }
}
