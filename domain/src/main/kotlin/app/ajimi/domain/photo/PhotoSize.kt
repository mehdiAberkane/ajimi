package app.ajimi.domain.photo

/** Taille de la copie gardée dans l'app : le plus grand côté ramené à [MAX_SIDE], jamais agrandi. */
object PhotoSize {
    const val MAX_SIDE = 1600
    const val WEBP_QUALITY = 80

    data class Size(val width: Int, val height: Int)

    fun fit(width: Int, height: Int, maxSide: Int = MAX_SIDE): Size {
        require(width > 0 && height > 0) { "Taille invalide" }
        val longest = maxOf(width, height)
        if (longest <= maxSide) return Size(width, height)
        val scale = maxSide.toDouble() / longest
        return Size(maxOf(1, Math.round(width * scale).toInt()), maxOf(1, Math.round(height * scale).toInt()))
    }

    /** Le facteur de sous-échantillonnage (puissance de 2) pour une vignette d'au moins [target] px. */
    fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        while (minOf(width, height) / (sample * 2) >= target) sample *= 2
        return sample
    }
}
