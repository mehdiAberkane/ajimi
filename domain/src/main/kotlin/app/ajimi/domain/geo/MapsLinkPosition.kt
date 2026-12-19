package app.ajimi.domain.geo

import kotlin.math.atan2
import kotlin.math.sqrt

/** Une position en degrés. */
data class LatLng(val latitude: Double, val longitude: Double)

/**
 * La position approximative cachée dans un lien Google Maps (AJI-15), lue hors ligne.
 *
 * Les liens enregistrés ressemblent à `…/data=!4m2!3m1!1s0x47e66e2964e34e2d:0x8ddca9ee380ef7e0`. Le premier nombre est
 * une case géographique au format S2 (libre, publié par Google) : son centre tombe en général à moins de 500 m du lieu,
 * parfois à quelques kilomètres. Format non documenté par Google : la position n'est donc jamais enregistrée, seulement
 * calculée pour un tri ou une distance, et toujours dite approximative.
 */
object MapsLinkPosition {
    private val featureId = Regex("!1s0x([0-9a-fA-F]{1,16}):0x[0-9a-fA-F]{1,16}")

    /** La position du lien, ou `null` s'il n'en contient pas. */
    fun of(url: String): LatLng? {
        val hex = featureId.find(url)?.groupValues?.get(1) ?: return null
        return cellCenter(hex.toULong(16).toLong())
    }

    // Le parcours de Hilbert des cases S2 : position (2 bits) → (i, j) selon l'orientation, et changement d'orientation.
    private val posToIJ = arrayOf(intArrayOf(0, 1, 3, 2), intArrayOf(0, 2, 3, 1), intArrayOf(3, 2, 0, 1), intArrayOf(3, 1, 0, 2))
    private val posToOrientation = intArrayOf(1, 0, 0, 3)
    private const val MAX_LEVEL = 30

    /** Le centre de la case S2 [id], ou `null` si [id] n'en est pas une. */
    internal fun cellCenter(id: Long): LatLng? {
        if (id == 0L) return null
        val face = (id ushr 61).toInt()
        if (face > 5) return null
        val level = MAX_LEVEL - java.lang.Long.numberOfTrailingZeros(id) / 2
        if (level < 0) return null
        var i = 0L
        var j = 0L
        var orientation = face and 1
        for (k in 1..level) {
            val pos = ((id ushr (61 - 2 * k)) and 3).toInt()
            val ij = posToIJ[orientation][pos]
            i = (i shl 1) or (ij shr 1).toLong()
            j = (j shl 1) or (ij and 1).toLong()
            orientation = orientation xor posToOrientation[pos]
        }
        // Le centre de la case : la moitié de sa taille en plus, sur une grille de 2^30 cases par côté.
        val shift = MAX_LEVEL - level
        val size = (1L shl shift).toDouble()
        val s = ((i shl shift) + size / 2) / (1L shl MAX_LEVEL)
        val t = ((j shl shift) + size / 2) / (1L shl MAX_LEVEL)
        val (x, y, z) = xyz(face, uv(s), uv(t))
        return LatLng(Math.toDegrees(atan2(z, sqrt(x * x + y * y))), Math.toDegrees(atan2(y, x)))
    }

    /** La projection quadratique de S2. */
    private fun uv(st: Double): Double = if (st >= 0.5) (4 * st * st - 1) / 3 else (1 - 4 * (1 - st) * (1 - st)) / 3

    private fun xyz(face: Int, u: Double, v: Double): Triple<Double, Double, Double> = when (face) {
        0 -> Triple(1.0, u, v)
        1 -> Triple(-u, 1.0, v)
        2 -> Triple(-u, -v, 1.0)
        3 -> Triple(-1.0, -v, -u)
        4 -> Triple(v, -1.0, -u)
        else -> Triple(v, u, -1.0)
    }
}
