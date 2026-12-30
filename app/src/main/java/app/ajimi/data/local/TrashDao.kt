package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Un élément supprimé. [type] : voir EntityType.wire. Vide ou nul : sans objet pour ce type. */
data class TrashRow(
    val type: String,
    val id: String,
    val name: String,
    val restaurantName: String,
    val epochDay: Long?,
    /** L'année seule d'une visite, quand son jour est inconnu. */
    val visitYear: Int?,
    val sha256: String,
    val deletedAt: Long,
)

/** La corbeille (AJI-155) : rien de nouveau en base, seulement ce qui porte une date de suppression. */
@Dao
interface TrashDao {
    /**
     * Ce qui a été supprimé après [since]. Ne sont pas proposés :
     * - une fiche fusionnée dans une autre : la synchro la viderait aussitôt au profit de celle qui la remplace ;
     * - une visite, un plat, une photo ou une envie dont la fiche ou la visite est supprimée : c'est elle qu'on restaure ;
     * - une envie retirée parce que le plat a été goûté.
     */
    @Query(
        """
        SELECT 'restaurant' AS type, r.id AS id, r.name AS name, '' AS restaurantName, NULL AS epochDay, NULL AS visitYear, '' AS sha256,
            r.deletedAt AS deletedAt
        FROM restaurant r
        WHERE r.deletedAt > :since
            AND NOT EXISTS (SELECT 1 FROM restaurant_verdict m WHERE m.firstId = r.id AND m.same = 1 AND m.deletedAt IS NULL)
        UNION ALL
        SELECT 'visit', v.id, '', r.name, v.dateEpochDay, v.visitYear, '', v.deletedAt
        FROM visit v JOIN restaurant r ON r.id = v.restaurantId AND r.deletedAt IS NULL
        WHERE v.deletedAt > :since
        UNION ALL
        SELECT 'dish', d.id, d.name, r.name, v.dateEpochDay, v.visitYear, '', d.deletedAt
        FROM dish d JOIN visit v ON v.id = d.visitId AND v.deletedAt IS NULL
            JOIN restaurant r ON r.id = v.restaurantId AND r.deletedAt IS NULL
        WHERE d.deletedAt > :since
        UNION ALL
        SELECT 'photo', p.id, '', r.name, v.dateEpochDay, v.visitYear, p.sha256, p.deletedAt
        FROM photo p JOIN visit v ON v.id = p.visitId AND v.deletedAt IS NULL
            JOIN restaurant r ON r.id = v.restaurantId AND r.deletedAt IS NULL
        WHERE p.deletedAt > :since
        UNION ALL
        SELECT 'photo', p.id, '', r.name, NULL, NULL, p.sha256, p.deletedAt
        FROM photo p JOIN restaurant r ON r.id = p.restaurantId AND r.deletedAt IS NULL
        WHERE p.deletedAt > :since
        UNION ALL
        SELECT 'dish_wish', w.id, w.name, r.name, NULL, NULL, '', w.deletedAt
        FROM dish_wish w JOIN restaurant r ON r.id = w.restaurantId AND r.deletedAt IS NULL
        WHERE w.deletedAt > :since AND NOT EXISTS (
            SELECT 1 FROM dish d JOIN visit v ON v.id = d.visitId AND v.deletedAt IS NULL
            WHERE v.restaurantId = w.restaurantId AND d.deletedAt IS NULL AND TRIM(d.name) = w.name COLLATE NOCASE
        )
        UNION ALL
        SELECT 'outing', o.id, o.title, COALESCE(r.name, ''), o.dateEpochDay, NULL, '', o.deletedAt
        FROM outing o LEFT JOIN restaurant r ON r.id = o.restaurantId AND r.deletedAt IS NULL
        WHERE o.deletedAt > :since
        UNION ALL
        SELECT 'person', id, name, '', NULL, NULL, '', deletedAt FROM person WHERE deletedAt > :since
        UNION ALL
        SELECT 'theme_list', id, name, '', NULL, NULL, '', deletedAt FROM theme_list WHERE deletedAt > :since
        ORDER BY deletedAt DESC
        """,
    )
    fun observe(since: Long): Flow<List<TrashRow>>
}
