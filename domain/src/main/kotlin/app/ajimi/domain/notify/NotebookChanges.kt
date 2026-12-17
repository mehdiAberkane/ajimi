package app.ajimi.domain.notify

import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Ce que les autres membres ont changé dans le carnet, d'après les entrées reçues et appliquées
 * à une synchro : de quoi prévenir par une notification.
 *
 * Une fiche créée s'écrit avec tous ses champs, dont `createdAt` ; une modification n'écrit que les
 * champs changés. Une visite ajoutée compte comme une modification de son resto. Les suppressions et
 * les notes seules ne préviennent pas, ni un changement du seul type de cuisine : renommer un type, ou le ranger
 * comme dans la liste, touche d'un coup tous ses restos (AJI-67).
 */
data class NotebookChanges(
    /** Restos ajoutés, dans l'ordre de réception. */
    val added: List<String>,
    /** Restos modifiés (ou avec une nouvelle visite), hors ajoutés. */
    val changed: List<String>,
    /** Les membres auteurs de ces changements. */
    val authors: List<String>,
) {
    val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty()

    /** Le seul resto concerné, ou `null` s'il y en a plusieurs. */
    val onlyRestaurant: String? get() = (added + changed).singleOrNull()

    companion object {
        private val CUISINE_ONLY = setOf("cuisine")
        private const val CREATED_AT = "createdAt"
        private const val RESTAURANT_ID = "restaurantId"

        /** @param me le membre de ce téléphone : ses propres changements ne le préviennent pas. */
        fun of(entries: List<JournalEntry>, me: String?): NotebookChanges {
            val added = LinkedHashSet<String>()
            val changed = LinkedHashSet<String>()
            val authors = LinkedHashSet<String>()
            for (entry in entries) {
                if (entry.authorId == me) continue
                // Une création écrit aussi `deletedAt: null` : seule une date marque une suppression.
                if (entry.fields[JournalEntry.FIELD_DELETED_AT].let { it != null && it !is JsonNull }) continue
                if (entry.entityType == EntityType.RESTAURANT.wire && entry.fields.keys == CUISINE_ONLY) continue
                val restaurant = when (EntityType.fromWire(entry.entityType)) {
                    EntityType.RESTAURANT -> {
                        if (entry.fields.containsKey(CREATED_AT)) added += entry.entityId
                        entry.entityId
                    }
                    EntityType.VISIT -> entry.fields[RESTAURANT_ID]
                        ?.takeIf { entry.fields.containsKey(CREATED_AT) }
                        ?.let { (it as? JsonPrimitive)?.contentOrNull }
                    else -> null
                } ?: continue
                if (restaurant !in added) changed += restaurant
                authors += entry.authorId
            }
            return NotebookChanges(added.toList(), (changed - added).toList(), authors.toList())
        }
    }
}
