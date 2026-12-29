package app.ajimi.data

import android.net.Uri
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.PhotoDao
import app.ajimi.data.local.PhotoEntity
import app.ajimi.data.photo.PhotoImporter
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.photo.Memory
import app.ajimi.domain.photo.PhotoKind
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PhotoRepository @Inject constructor(
    private val dao: PhotoDao,
    private val importer: PhotoImporter,
    private val session: NotebookSession,
) {
    fun observeForRestaurant(restaurantId: String): Flow<List<PhotoEntity>> = dao.observeForRestaurant(restaurantId)

    /** Toutes celles du carnet, pour « Souvenirs » (AJI-159). */
    fun observeMemories(): Flow<List<Memory>> = dao.observeMemories()

    /** Celles de la fiche elle-même (AJI-160). */
    fun observeOfPlace(restaurantId: String): Flow<List<PhotoEntity>> = dao.observeOfPlace(restaurantId)

    /** @return faux si l'image n'a pas pu être lue. */
    suspend fun add(visitId: String, uri: Uri): Boolean = import(uri) { it.copy(visitId = visitId) }

    /** Range l'image sur la fiche, sans visite. @return faux si elle n'a pas pu être lue. */
    suspend fun addToPlace(restaurantId: String, kind: PhotoKind, uri: Uri): Boolean =
        import(uri) { it.copy(restaurantId = restaurantId, kind = kind.wire) }

    private suspend fun import(uri: Uri, now: Long = System.currentTimeMillis(), place: (PhotoEntity) -> PhotoEntity): Boolean {
        val imported = importer.import(uri) ?: return false
        val photo = PhotoEntity(
            id = UuidV7.generate(now),
            sha256 = imported.sha256,
            width = imported.width,
            height = imported.height,
            createdAt = now,
        ).let(place)
        session.put(EntityType.PHOTO, photo.id, photo, PhotoEntity.serializer())
        return true
    }

    /** Retire la photo du carnet, chez tous les membres. Le fichier est effacé plus tard, par PhotoCleanup. */
    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.PHOTO, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }
}
