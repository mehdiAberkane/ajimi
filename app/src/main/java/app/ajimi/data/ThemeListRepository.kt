package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.ThemeListDao
import app.ajimi.data.local.ThemeListEntity
import app.ajimi.data.local.ThemeListItemEntity
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.lists.ThemeList
import app.ajimi.domain.lists.ThemeListMembership
import app.ajimi.domain.lists.ThemeLists
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Les liens à écrire pour qu'un resto soit exactement dans les listes [wanted]. */
internal fun membershipChanges(
    restaurantId: String,
    existing: List<ThemeListItemEntity>,
    wanted: Set<String>,
    now: Long,
): List<Pair<ThemeListItemEntity?, ThemeListItemEntity>> {
    val byList = existing.associateBy { it.listId }
    val added = wanted.mapNotNull { listId ->
        val before = byList[listId]
        if (before != null && before.deletedAt == null) return@mapNotNull null
        val base = before ?: ThemeListItemEntity(ThemeLists.itemIdFor(listId, restaurantId), listId, restaurantId)
        before to base.copy(deletedAt = null)
    }
    val removed = existing.filter { it.deletedAt == null && it.listId !in wanted }.map { it to it.copy(deletedAt = now) }
    return added + removed
}

/** Les listes thématiques du carnet (AJI-100) : créées, renommées, supprimées, et les restos qu'on y range. */
@Singleton
class ThemeListRepository @Inject constructor(private val dao: ThemeListDao, private val session: NotebookSession) {
    fun observeLists(): Flow<List<ThemeList>> = dao.observeLists().map(ThemeLists::sorted)

    /** Resto → ses listes, rangées par nom. */
    fun observeMemberships(): Flow<Map<String, List<ThemeListMembership>>> = dao.observeMemberships().map { rows ->
        rows.groupBy { it.restaurantId }.mapValues { (_, list) -> list.sortedBy { ThemeLists.key(it.name) } }
    }

    /**
     * La liste qui porte ce nom, créée si besoin (ou rétablie si elle avait été supprimée).
     * @return son id, ou `null` si le nom est invalide.
     */
    suspend fun findOrCreate(rawName: String, now: Long = System.currentTimeMillis()): String? {
        val name = ThemeLists.clean(rawName) ?: return null
        ThemeLists.named(dao.observeLists().first(), name)?.let { return it.id }
        // L'id tiré du nom peut être pris par une liste renommée depuis : la nouvelle en prend un autre.
        val derived = ThemeLists.idFor(name)
        val before = dao.list(derived)
        val id = if (before != null && before.deletedAt == null) UuidV7.generate() else derived
        val previous = if (id == derived) before else null
        val after = (previous ?: ThemeListEntity(id = id, createdAt = now)).copy(name = name, deletedAt = null)
        session.save(EntityType.THEME_LIST, id, previous, after, ThemeListEntity.serializer())
        return id
    }

    /** @return faux si le nom est invalide ou déjà pris par une autre liste. Les restos restent rangés. */
    suspend fun rename(id: String, rawName: String): Boolean {
        val name = ThemeLists.clean(rawName) ?: return false
        if (ThemeLists.named(dao.observeLists().first(), name).let { it != null && it.id != id }) return false
        session.patch(EntityType.THEME_LIST, id, mapOf("name" to JsonPrimitive(name)))
        return true
    }

    /** La liste disparaît ; ses restos restent au carnet. */
    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.THEME_LIST, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }

    /** Range le resto dans exactement ces listes. */
    suspend fun setLists(restaurantId: String, listIds: Set<String>, now: Long = System.currentTimeMillis()) {
        val changes = membershipChanges(restaurantId, dao.itemsFor(restaurantId), listIds, now)
        if (changes.isEmpty()) return
        session.together {
            changes.forEach { (before, after) ->
                session.save(EntityType.THEME_LIST_ITEM, after.id, before, after, ThemeListItemEntity.serializer())
            }
        }
    }
}
