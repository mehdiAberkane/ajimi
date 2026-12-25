package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.TrashDao
import app.ajimi.data.local.TrashRow
import app.ajimi.data.photo.PhotoCleanup
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonNull
import javax.inject.Inject
import javax.inject.Singleton

/** Un élément de la corbeille ; [daysLeft] : jours restants avant qu'il la quitte, au moins 1. */
data class TrashItem(val type: EntityType, val row: TrashRow, val daysLeft: Int)

/**
 * La corbeille (AJI-155) : ce qui a été supprimé, ici ou sur l'autre téléphone, depuis moins de 30 jours.
 *
 * Supprimer une fiche ou une visite ne marque qu'elle : ses visites, plats, notes et photos restent en base, cachés.
 * La restaurer les ramène donc tous, en une seule entrée du journal, sur chaque téléphone.
 */
@Singleton
class TrashRepository @Inject constructor(private val dao: TrashDao, private val session: NotebookSession) {
    /** Par type, dans l'ordre de [TYPES], puis du plus récent au plus ancien. */
    fun observe(now: Long = System.currentTimeMillis()): Flow<List<TrashItem>> = dao.observe(now - KEPT_MS).map { rows ->
        rows.mapNotNull { row ->
            val type = EntityType.fromWire(row.type)?.takeIf { it in TYPES } ?: return@mapNotNull null
            TrashItem(type, row, daysLeft(row.deletedAt, now))
        }.sortedBy { TYPES.indexOf(it.type) }
    }

    suspend fun restore(type: EntityType, id: String) {
        require(type in TYPES) { "Pas dans la corbeille : $type" }
        session.patch(type, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonNull))
    }

    companion object {
        /** Pas plus longtemps que les fichiers des photos, effacés après ce délai. */
        val KEPT_MS = PhotoCleanup.DELAY_MS
        val TYPES = listOf(
            EntityType.RESTAURANT,
            EntityType.VISIT,
            EntityType.DISH,
            EntityType.PHOTO,
            EntityType.DISH_WISH,
            EntityType.OUTING,
            EntityType.PERSON,
            EntityType.THEME_LIST,
        )
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Une date en avance (l'horloge d'un autre téléphone) compte comme maintenant. */
        internal fun daysLeft(deletedAt: Long, now: Long): Int {
            val left = KEPT_MS - (now - deletedAt)
            return ((left + DAY_MS - 1) / DAY_MS).coerceIn(1, KEPT_MS / DAY_MS).toInt()
        }
    }
}
