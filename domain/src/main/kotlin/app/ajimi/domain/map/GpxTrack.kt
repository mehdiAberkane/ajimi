package app.ajimi.domain.map

data class TrackPoint(val latitude: Double, val longitude: Double)

/**
 * Une trace GPX (AJI-59) : ses tronçons, dans l'ordre. Deux tronçons ne sont pas reliés entre eux :
 * l'enregistrement s'est interrompu, rien ne dit par où l'on est passé.
 */
data class GpxTrack(val segments: List<List<TrackPoint>>) {
    val bounds: Bounds = segments.flatten().let { points ->
        Bounds(
            south = points.minOf { it.latitude },
            west = points.minOf { it.longitude },
            north = points.maxOf { it.latitude },
            east = points.maxOf { it.longitude },
        )
    }

    companion object {
        const val MAX_BYTES = 10 * 1024 * 1024

        /** Balises lues au plus : points, tronçons et itinéraires. */
        const val MAX_TAGS = 200_000

        /** Deux points plus proches que cela n'apportent rien à la recherche de restos. */
        const val MIN_STEP_KM = 0.02

        private val tag = Regex("<(?:[A-Za-z][\\w.-]*:)?(gpx|trkseg|rte|trkpt|rtept)\\b([^<>]*)>")
        private val latitude = Regex("\\blat\\s*=\\s*[\"']([^\"']{1,40})[\"']")
        private val longitude = Regex("\\blon\\s*=\\s*[\"']([^\"']{1,40})[\"']")

        /**
         * Lit les points d'un fichier GPX, qui vient de n'importe où : pas d'analyseur XML, donc ni entité
         * ni référence externe à résoudre. Seules les positions sont gardées (ni heures, ni noms).
         * Sans trace enregistrée, on prend l'itinéraire prévu (`rte`).
         *
         * @return `null` si ce n'est pas un GPX, s'il est trop gros, ou s'il n'a pas deux points distincts.
         */
        fun parse(text: String): GpxTrack? {
            if (text.length > MAX_BYTES) return null
            val tracks = mutableListOf<MutableList<TrackPoint>>()
            val routes = mutableListOf<MutableList<TrackPoint>>()
            var isGpx = false
            var count = 0
            for (match in tag.findAll(withoutComments(text))) {
                if (++count > MAX_TAGS) return null
                val attributes = match.groupValues[2]
                when (match.groupValues[1]) {
                    "gpx" -> isGpx = true
                    "trkseg" -> tracks += mutableListOf<TrackPoint>()
                    "rte" -> routes += mutableListOf<TrackPoint>()
                    else -> {
                        val point = point(attributes) ?: continue
                        val target = (if (match.groupValues[1] == "trkpt") tracks else routes).lastOrNull() ?: continue
                        val last = target.lastOrNull()
                        if (last == null || Geo.distanceKm(last, point) >= MIN_STEP_KM) target += point
                    }
                }
            }
            if (!isGpx) return null
            val segments = tracks.filter { it.size >= 2 }.ifEmpty { routes.filter { it.size >= 2 } }
            return segments.takeIf { it.isNotEmpty() }?.let(::GpxTrack)
        }

        /** En un seul passage, même si le fichier ouvre des milliers de commentaires sans les fermer. */
        private fun withoutComments(text: String): String {
            if ("<!--" !in text) return text
            return buildString(text.length) {
                var from = 0
                while (true) {
                    val start = text.indexOf("<!--", from)
                    append(text, from, if (start < 0) text.length else start)
                    if (start < 0) break
                    val end = text.indexOf("-->", start + 4)
                    if (end < 0) break
                    from = end + 3
                }
            }
        }

        private fun point(attributes: String): TrackPoint? {
            val lat = latitude.find(attributes)?.groupValues?.get(1)?.trim()?.toDoubleOrNull()
            val lon = longitude.find(attributes)?.groupValues?.get(1)?.trim()?.toDoubleOrNull()
            return if (MapPins.hasPosition(lat, lon)) TrackPoint(lat!!, lon!!) else null
        }
    }
}
