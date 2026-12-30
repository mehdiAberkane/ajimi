package app.ajimi.data

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.PersonDao
import app.ajimi.data.local.PersonEntity
import app.ajimi.data.local.PersonSummary
import app.ajimi.data.local.PersonVisit
import app.ajimi.data.local.RestaurantPerson
import app.ajimi.data.local.VisitPersonEntity
import app.ajimi.data.local.VisitPersonName
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.person.Diet
import app.ajimi.domain.person.Diets
import app.ajimi.domain.person.PersonName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/** Les liens à écrire pour qu'une visite ait exactement [wanted] comme personnes. */
internal fun linkChanges(
    visitId: String,
    existing: List<VisitPersonEntity>,
    wanted: Set<String>,
    now: Long,
): List<Pair<VisitPersonEntity?, VisitPersonEntity>> {
    val byPerson = existing.associateBy { it.personId }
    val added = wanted.mapNotNull { personId ->
        val before = byPerson[personId]
        if (before != null && before.deletedAt == null) return@mapNotNull null
        val base = before ?: VisitPersonEntity(VisitPersonEntity.idFor(visitId, personId), visitId, personId)
        before to base.copy(deletedAt = null)
    }
    val removed = existing.filter { it.deletedAt == null && it.personId !in wanted }.map { it to it.copy(deletedAt = now) }
    return added + removed
}

@Singleton
class PersonRepository @Inject constructor(private val dao: PersonDao, private val session: NotebookSession) {
    fun observeAll(): Flow<List<PersonSummary>> = dao.observeActive()
    fun observe(id: String): Flow<PersonEntity?> = dao.observe(id)
    fun observeForRestaurant(restaurantId: String): Flow<List<VisitPersonName>> = dao.observeForRestaurant(restaurantId)
    fun observeVisits(personId: String): Flow<List<PersonVisit>> = dao.observeVisits(personId)
    fun observeRestaurantIds(personId: String): Flow<List<String>> = dao.observeRestaurantIds(personId)
    fun observeRestaurantPeople(): Flow<List<RestaurantPerson>> = dao.observeRestaurantPeople()
    suspend fun peopleForVisit(visitId: String): List<PersonEntity> = dao.peopleForVisit(visitId)

    /**
     * La personne qui porte ce nom, créée si besoin (ou rétablie si elle avait été supprimée).
     * @return son id, ou `null` si le nom est invalide.
     */
    suspend fun findOrCreate(rawName: String, now: Long = System.currentTimeMillis()): String? {
        val name = PersonName.clean(rawName) ?: return null
        // Une personne renommée garde son id d'origine : on la retrouve d'abord par son nom actuel.
        val key = PersonName.key(name)
        val id = PersonName.idFor(name)
        val before = dao.get(id)
        // Le cas courant, sans rien parcourir : la personne porte encore le nom qui lui a donné son id (AJI-95).
        if (before != null && before.deletedAt == null && PersonName.key(before.name) == key) return id
        dao.activeNames().firstOrNull { PersonName.key(it.name) == key }?.let { return it.id }
        if (before != null && before.deletedAt == null) return id
        val after = (before ?: PersonEntity(id = id, createdAt = now)).copy(name = name, deletedAt = null)
        session.save(EntityType.PERSON, id, before, after, PersonEntity.serializer())
        return id
    }

    /** @return faux si le nom est invalide. L'id ne change pas : les visites restent liées. */
    suspend fun rename(id: String, rawName: String): Boolean {
        val name = PersonName.clean(rawName) ?: return false
        session.patch(EntityType.PERSON, id, mapOf("name" to JsonPrimitive(name)))
        return true
    }

    /** Coche ou décoche un régime de la personne (AJI-163). */
    suspend fun toggleDiet(id: String, diet: Diet) {
        val person = dao.get(id) ?: return
        session.patch(EntityType.PERSON, id, mapOf("diets" to JsonArray(Diets.toggle(person.diets, diet).map(::JsonPrimitive))))
    }

    /** La personne disparaît du carnet ; les visites restent, sans elle. */
    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.PERSON, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }

    /** Fixe les personnes présentes à une visite. */
    suspend fun setVisitPeople(visitId: String, personIds: Set<String>, now: Long = System.currentTimeMillis()) {
        linkChanges(visitId, dao.linksForVisit(visitId), personIds, now).forEach { (before, after) ->
            session.save(EntityType.VISIT_PERSON, after.id, before, after, VisitPersonEntity.serializer())
        }
    }
}
