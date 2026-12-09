package app.ajimi.data

import android.net.Uri
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.PhotoDao
import app.ajimi.data.local.PhotoEntity
import app.ajimi.data.photo.PhotoImporter
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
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

    /** @return faux si l'image n'a pas pu être lue. */
    suspend fun add(visitId: String, uri: Uri, now: Long = System.currentTimeMillis()): Boolean {
        val imported = importer.import(uri) ?: return false
        val photo = PhotoEntity(
            id = UuidV7.generate(now),
            visitId = visitId,
            sha256 = imported.sha256,
            width = imported.width,
            height = imported.height,
            createdAt = now,
        )
        session.put(EntityType.PHOTO, photo.id, photo, PhotoEntity.serializer())
        return true
    }

    /** Retire la photo de la visite, chez tous les membres. Le fichier reste tant qu'une autre visite peut s'en servir. */
    suspend fun delete(id: String, now: Long = System.currentTimeMillis()) {
        session.patch(EntityType.PHOTO, id, mapOf(JournalEntry.FIELD_DELETED_AT to JsonPrimitive(now)))
    }
}
