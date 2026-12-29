package app.ajimi.domain.restaurant

import app.ajimi.domain.hours.Closures
import app.ajimi.domain.person.Diets
import app.ajimi.domain.takeout.GoogleSavedLists
import app.ajimi.domain.text.TextKey

/** La fiche gardée après une fusion ; [noteCut] : les deux notes ne tiennent pas ensemble, la fin est perdue. */
data class MergedRestaurant(val fields: RestaurantFields, val placeId: String, val noteCut: Boolean)

/** Où vont les visites des fiches fusionnées, et les fiches à rétablir. */
data class MergeTargets(val targets: Map<String, String>, val restore: Set<String>)

/** La fusion de deux fiches d'un même lieu (AJI-57). */
object RestaurantMerges {
    private const val ID_PREFIX = "merge:"
    private const val DISTINCT_PREFIX = "distinct:"

    /** Une fiche n'est fusionnée que dans une seule autre, sur tous les téléphones. */
    fun idFor(fromId: String): String = ID_PREFIX + fromId

    /** L'id du « ce ne sont pas les mêmes » d'une paire ([DuplicatePair.key]). */
    fun distinctIdFor(pairKey: String): String = DISTINCT_PREFIX + pairKey

    /**
     * La fiche gardée, complétée par l'autre : ce qu'elle a déjà ne change pas, ses trous sont remplis. Les tags et les
     * notes s'ajoutent. Un lien Google Maps l'emporte sur un autre lien, qui passe alors dans la note.
     */
    fun merge(kept: RestaurantFields, keptPlaceId: String, other: RestaurantFields, otherPlaceId: String): MergedRestaurant {
        val fromOther = kept.sourceUrl.isEmpty() || (!isMaps(kept.sourceUrl) && isMaps(other.sourceUrl))
        val url = if (fromOther) other.sourceUrl else kept.sourceUrl
        val lostLink = listOf(kept.sourceUrl, other.sourceUrl).firstOrNull { it.isNotEmpty() && it != url && !isMaps(it) }
        val note = listOfNotNull(kept.note, other.note, lostLink)
            .fold("") { all, part ->
                when {
                    part.isEmpty() || part in all -> all
                    all.isEmpty() -> part
                    else -> "$all\n\n$part"
                }
            }
        // Une position va avec son adresse : jamais la latitude de l'une et la longitude de l'autre.
        val hasPosition = kept.latitude != null && kept.longitude != null
        val fields = kept.copy(
            address = kept.address.ifEmpty { other.address },
            district = kept.district.ifEmpty { other.district },
            cuisine = kept.cuisine.ifEmpty { other.cuisine },
            priceLevel = kept.priceLevel ?: other.priceLevel,
            tags = (kept.tags + other.tags).distinctBy(TextKey::of).take(Tags.MAX_COUNT),
            recommendedBy = kept.recommendedBy.ifEmpty { other.recommendedBy },
            note = note.take(RestaurantForm.NOTE_MAX),
            sourceUrl = url,
            latitude = if (hasPosition) kept.latitude else other.latitude,
            longitude = if (hasPosition) kept.longitude else other.longitude,
            openingHours = kept.openingHours.ifEmpty { other.openingHours },
            // « Ouvert » est aussi la valeur de départ : un « fermé » noté sur l'autre fiche ne doit pas se perdre.
            status = if (kept.status == PlaceStatus.OPEN) other.status else kept.status,
            phone = kept.phone.ifEmpty { other.phone },
            bookingUrl = kept.bookingUrl.ifEmpty { other.bookingUrl },
            closures = Closures.clean(kept.closures + other.closures),
            diets = Diets.clean(kept.diets + other.diets),
        )
        val placeId = if (fromOther) otherPlaceId.ifEmpty { keptPlaceId } else keptPlaceId.ifEmpty { otherPlaceId }
        return MergedRestaurant(fields, placeId, noteCut = note.length > RestaurantForm.NOTE_MAX)
    }

    private fun isMaps(url: String) = GoogleSavedLists.isGoogleMapsUrl(url)

    /**
     * Suit [merges] (fiche → celle qui la remplace) jusqu'au bout : A dans B, puis B dans C, donne C pour les deux.
     *
     * Deux téléphones hors ligne peuvent fusionner les deux mêmes fiches en sens inverse : chacune remplace l'autre, et
     * les deux disparaîtraient. Celle au plus petit id est alors rétablie : le même choix sur tous les téléphones.
     */
    fun resolve(merges: Map<String, String>): MergeTargets {
        val restore = mutableSetOf<String>()
        val targets = merges.keys.associateWith { start ->
            val path = linkedSetOf(start)
            var at = start
            while (true) {
                val next = merges[at] ?: break
                if (!path.add(next)) {
                    at = path.dropWhile { it != next }.min()
                    restore += at
                    break
                }
                at = next
            }
            at
        }
        return MergeTargets(targets.filter { (from, into) -> from != into }, restore)
    }
}
