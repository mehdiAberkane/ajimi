package app.ajimi.data.journal

import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.ApplyOutcome
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.JournalEntry
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Une date fausse, ici ou chez l'autre, ne bloque pas les écritures (AJI-111). */
@RunWith(RobolectricTestRunner::class)
class WrongDateTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val year = 365 * 24 * 60 * 60 * 1000L

    @AfterTest
    fun close() = phone.close()

    private fun fields(name: String) = RestaurantFields(name, "", "", "", null, emptyList(), "", "")

    private fun repository(session: NotebookSession) = RestaurantRepository(phone.db.restaurantDao(), session)

    @Test
    fun `an entry from the future kept aside does not block writing after a restart`() = runTest {
        phone.start()
        val author = UuidV7.generate()
        val future = JournalEntry(
            UuidV7.generate(),
            phone.notebookId,
            author,
            Hlc(System.currentTimeMillis() + year, 0, author).encode(),
            JournalEntry.SCHEMA_VERSION,
            EntityType.RESTAURANT.wire,
            "r1",
            buildJsonObject { put("name", "En 2099") },
        )
        assertEquals(ApplyOutcome.DEFERRED, phone.session.parts().applier.apply(future, fromRemote = true))

        val restarted = repository(phone.newSession())
        val id = restarted.save(null, fields("Aujourd'hui"))
        assertEquals("Aujourd'hui", restarted.get(id)?.name)
    }

    @Test
    fun `a phone that wrote a year ahead writes again once its date is right`() = runTest {
        phone.start()
        phone.session.wallClock = { System.currentTimeMillis() + year }
        val id = repository(phone.session).save(null, fields("Trop tôt"))

        // La date est corrigée, l'app encore ouverte.
        phone.session.wallClock = System::currentTimeMillis
        repository(phone.session).save(id, fields("Corrigé"))
        assertEquals("Corrigé", repository(phone.session).get(id)?.name)

        // Puis après un redémarrage.
        val restarted = repository(phone.newSession())
        restarted.save(id, fields("Encore"))
        assertEquals("Encore", restarted.get(id)?.name)
    }
}
