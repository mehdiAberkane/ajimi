package app.ajimi.domain.journal

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Les entités du carnet, sous le nom qu'elles portent dans le journal (et donc sur le serveur). */
enum class EntityType(val wire: String) {
    MEMBER("member"),
    RESTAURANT("restaurant"),
    VISIT("visit"),
    DISH("dish"),
    RATING("rating"),
    PERSON("person"),
    VISIT_PERSON("visit_person"),
    PHOTO("photo"),

    /** Une sortie prévue (AJI-29). Une version plus ancienne de l'app la garde pour plus tard. */
    OUTING("outing"),

    /** Un type de cuisine de la liste (AJI-67). Une version plus ancienne de l'app le garde pour plus tard. */
    CUISINE("cuisine"),

    /** Une liste thématique (AJI-100), et un resto rangé dans une liste. Une version plus ancienne les garde pour plus tard. */
    THEME_LIST("theme_list"),
    THEME_LIST_ITEM("theme_list_item"),

    /** Les choix d'un membre pour ce soir (AJI-103). Une version plus ancienne de l'app les garde pour plus tard. */
    TONIGHT_VOTE("tonight_vote"),

    /** Un plat à goûter la prochaine fois dans un resto (AJI-98). */
    DISH_WISH("dish_wish"),

    /** « Le même resto » (fusion) ou « pas le même », dit de deux fiches (AJI-57). */
    RESTAURANT_VERDICT("restaurant_verdict"),

    /** L'avis d'un membre sur une visite (AJI-164). Une version plus ancienne de l'app le garde pour plus tard. */
    VISIT_OPINION("visit_opinion"),

    /** Les réglages communs du carnet, une seule ligne : le plafond du mois (AJI-162). Une version plus ancienne la garde pour plus tard. */
    NOTEBOOK_SETTINGS("notebook_settings"),
    ;

    companion object {
        fun fromWire(wire: String): EntityType? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * Une entrée du journal : un changement d'une entité, sur un ou plusieurs champs.
 *
 * Toute écriture, locale ou reçue d'un autre membre, passe par une entrée : rejouer le journal
 * redonne donc toujours le même carnet. Une suppression est un changement du champ `deletedAt`.
 */
@Serializable
data class JournalEntry(
    val id: String,
    val notebookId: String,
    val authorId: String,
    val hlc: String,
    val schemaVersion: Int,
    val entityType: String,
    val entityId: String,
    val fields: JsonObject,
) {
    companion object {
        const val SCHEMA_VERSION = 1
        const val FIELD_ID = "id"
        const val FIELD_DELETED_AT = "deletedAt"
    }
}

/** L'état d'une entité et l'horloge du dernier changement retenu pour chacun de ses champs. */
data class MergeResult(val state: JsonObject, val clocks: Map<String, String>, val changed: Boolean)

/**
 * Fusion « dernière écriture gagnante, champ par champ ».
 *
 * Un champ prend la valeur de [entry] seulement si l'horloge de l'entrée est plus récente que celle
 * du dernier changement retenu pour ce champ. Le résultat ne dépend donc pas de l'ordre d'arrivée des
 * entrées, et appliquer deux fois la même entrée ne change rien.
 */
object JournalMerge {
    /** @param winsTie à horloge égale, [entry] l'emporte sur ce champ : voir [JournalApplier]. */
    fun merge(
        current: JsonObject?,
        clocks: Map<String, String>,
        entry: JournalEntry,
        winsTie: (field: String) -> Boolean = { false },
    ): MergeResult {
        val state = (current ?: JsonObject(emptyMap())).toMutableMap()
        val newClocks = clocks.toMutableMap()
        var changed = false
        for ((field, value) in entry.fields) {
            if (field == JournalEntry.FIELD_ID) continue
            val previous = newClocks[field]
            if (previous == null || entry.hlc > previous || (entry.hlc == previous && winsTie(field))) {
                newClocks[field] = entry.hlc
                if (state[field] != value) changed = true
                state[field] = value
            }
        }
        if (state[JournalEntry.FIELD_ID] == null) {
            state[JournalEntry.FIELD_ID] = JsonPrimitive(entry.entityId)
            changed = true
        }
        return MergeResult(JsonObject(state), newClocks, changed || newClocks != clocks)
    }
}
