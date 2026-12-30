package app.ajimi.data.photo

import app.ajimi.data.DuplicateRepository
import app.ajimi.data.NoTransports
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.local.PhotoEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.photo.Memory
import app.ajimi.domain.photo.PhotoKind
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.sync.Sha256
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** La photo d'un resto sans visite (AJI-160), d'un téléphone à l'autre. Restos inventés. */
@RunWith(RobolectricTestRunner::class)
class PlacePhotoTest {
    private val mine = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val theirs = TestNotebook(mine.notebookId, UuidV7.generate())
    private val folder = InMemorySyncBackend()

    @AfterTest
    fun close() {
        mine.close()
        theirs.close()
    }

    private suspend fun sync(phone: TestNotebook) = assertTrue(
        phone.syncRunner(
            object : NoTransports() {
                override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
            },
        ).run(),
    )

    private suspend fun resto(name: String) = RestaurantRepository(mine.db.restaurantDao(), mine.session)
        .save(null, RestaurantFields(name, "", "", "", null, emptyList(), "", ""))

    private suspend fun photo(resto: String, content: String, kind: PhotoKind, at: Long): PhotoEntity {
        val bytes = content.toByteArray()
        val sha = Sha256.of(bytes)
        mine.photos.write(sha, bytes)
        val photo = PhotoEntity(UuidV7.generate(), "", sha, 10, 10, createdAt = at, restaurantId = resto, kind = kind.wire)
        mine.session.put(EntityType.PHOTO, photo.id, photo, PhotoEntity.serializer())
        return photo
    }

    @Test
    fun `a place to try shows its photo on the other phone, and the storefront stands for it in the lists`() = runTest {
        mine.start()
        theirs.start()
        val lu = resto("Chez Lu")
        val front = photo(lu, "devanture", PhotoKind.PLACE, 1)
        val menu = photo(lu, "carte", PhotoKind.MENU, 2)
        sync(mine)
        sync(theirs)
        assertEquals(listOf(front, menu), theirs.db.photoDao().observeOfPlace(lu).first())
        assertContentEquals("carte".toByteArray(), theirs.photos.read(menu.sha256))
        assertEquals(front.sha256, theirs.db.restaurantDao().observeSummaries().first().single().coverSha256)
        assertEquals(emptyList(), theirs.db.photoDao().observeForRestaurant(lu).first(), "aucune visite")

        // Dans « Souvenirs » (AJI-159), avec celle d'une visite, qui garde le jour de la visite.
        val visit = VisitEntity("v", lu, dateEpochDay = 20_000)
        mine.session.put(EntityType.VISIT, visit.id, visit, VisitEntity.serializer())
        val dinner = PhotoEntity(UuidV7.generate(), "v", Sha256.of(byteArrayOf(1)), 10, 10, createdAt = 3)
        mine.session.put(EntityType.PHOTO, dinner.id, dinner, PhotoEntity.serializer())
        val memories = mine.db.photoDao().observeMemories().first()
        assertEquals(listOf(front.id to "", menu.id to "", dinner.id to "v"), memories.map { it.id to it.visitId })
        assertEquals(Memory(dinner.id, dinner.sha256, "v", lu, "Chez Lu", 20_000), memories.last())
        mine.session.save(EntityType.VISIT, visit.id, visit, visit.copy(deletedAt = 4), VisitEntity.serializer())
        assertEquals(2, mine.db.photoDao().observeMemories().first().size)

        // Retirée, elle passe par la corbeille ; la fiche supprimée, ses photos ne servent plus.
        mine.db.photoDao().let { dao ->
            assertEquals(setOf(front.sha256, menu.sha256), dao.referencedHashes().toSet())
            mine.session.save(EntityType.PHOTO, front.id, front, front.copy(deletedAt = 5), PhotoEntity.serializer())
            assertEquals(
                "Chez Lu" to front.sha256,
                mine.db.trashDao().observe(0).first().single { it.type == "photo" }.let {
                    it.restaurantName to
                        it.sha256
                },
            )
            assertNull(mine.db.restaurantDao().observeSummaries().first().single().coverSha256, "la carte n'illustre pas le resto")
            RestaurantRepository(mine.db.restaurantDao(), mine.session).delete(lu)
            assertEquals(emptyList(), dao.referencedHashes())
            assertEquals(setOf(front.sha256, menu.sha256, dinner.sha256), dao.removedHashes().toSet())
        }
    }

    @Test
    fun `a merge keeps the photos of both cards`() = runTest {
        mine.start()
        val kept = resto("Takara")
        val other = resto("takara")
        photo(other, "devanture", PhotoKind.PLACE, 1)
        assertTrue(DuplicateRepository(mine.db.duplicateDao(), mine.db.restaurantDao(), mine.session).merge(kept, other))
        assertEquals(1, mine.db.photoDao().observeOfPlace(kept).first().size)
        assertEquals(1, mine.db.photoDao().referencedHashes().size)
    }
}
