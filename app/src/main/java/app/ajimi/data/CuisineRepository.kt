package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.CuisineDao
import app.ajimi.data.local.CuisineEntity
import app.ajimi.domain.cuisine.Cuisine
import app.ajimi.domain.cuisine.CuisineChange
import app.ajimi.domain.cuisine.CuisineRow
import app.ajimi.domain.cuisine.Cuisines
import app.ajimi.domain.journal.EntityType
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Les types de cuisine du carnet : la liste se modifie ici, les règles sont dans [Cuisines]. */
@Singleton
class CuisineRepository @Inject constructor(private val dao: CuisineDao, private val session: NotebookSession) {
    fun observe(): Flow<List<Cuisine>> = combine(dao.observeRows(), dao.observeUses(), Cuisines::list)

    suspend fun add(name: String) = apply(Cuisines.add(rows(), name))

    /** @return faux si le nouveau nom est invalide. */
    suspend fun rename(from: String, to: String): Boolean {
        apply(Cuisines.rename(rows(), uses(), from, to) ?: return false)
        return true
    }

    /** Les restos de ce type prennent [replacement], ou n'ont plus de type. */
    suspend fun remove(name: String, replacement: String = "") = apply(Cuisines.remove(rows(), uses(), name, replacement))

    /**
     * Donne le type [name] aux restos [ids] (AJI-69) ; avec [keepExisting], ceux qui en ont déjà un le gardent.
     * @return le nombre de restos modifiés, ou `null` si le nom est invalide.
     */
    suspend fun assign(ids: Collection<String>, name: String, keepExisting: Boolean): Int? {
        val uses = uses().associate { it.restaurantId to it.cuisine }
        val change = Cuisines.assign(rows(), ids.associateWith { uses[it].orEmpty() }, name, keepExisting) ?: return null
        apply(change)
        return change.restaurants.size
    }

    /** Réunit les types saisis à la main qui ne diffèrent que par les accents ou les majuscules. */
    suspend fun tidy() = apply(Cuisines.tidy(rows(), uses()))

    private suspend fun rows() = dao.observeRows().first()

    private suspend fun uses() = dao.observeUses().first()

    private suspend fun apply(change: CuisineChange) {
        if (change.isEmpty) return
        // Quitter l'écran au milieu d'un renommage ne doit pas laisser la moitié des restos avec l'ancien type.
        withContext(NonCancellable) {
            session.together {
                change.added.forEach { write(it) }
                change.restaurants.forEach { (id, cuisine) ->
                    session.patch(EntityType.RESTAURANT, id, mapOf("cuisine" to JsonPrimitive(cuisine)))
                }
                change.removed.forEach { write(it) }
            }
        }
    }

    private suspend fun write(row: CuisineRow, now: Long = System.currentTimeMillis()) {
        val before = dao.get(row.id)
        val after = (before ?: CuisineEntity(id = row.id, createdAt = now))
            .copy(name = row.name, deletedAt = if (row.deleted) now else null)
        session.save(EntityType.CUISINE, row.id, before, after, CuisineEntity.serializer())
    }
}
