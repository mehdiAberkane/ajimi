package app.ajimi.data.person

import app.ajimi.data.PersonRepository
import app.ajimi.data.TestNotebook
import app.ajimi.domain.journal.UuidV7
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** Retrouver une personne par son nom (AJI-95), sans relire toutes les personnes avec leurs visites. Noms inventés. */
@RunWith(RobolectricTestRunner::class)
class PersonFindTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val persons by lazy { PersonRepository(phone.db.personDao(), phone.session) }

    @AfterTest
    fun close() = phone.close()

    @Test
    fun `a person is found by name, accents and case aside, even after being renamed`() = runTest {
        phone.start()
        val elo = persons.findOrCreate("Élodie")!!
        assertEquals(elo, persons.findOrCreate("elodie"))
        assertEquals(elo, persons.findOrCreate("  ELODIE "))
        assertNull(persons.findOrCreate("   "))

        persons.rename(elo, "Élo")
        assertEquals(elo, persons.findOrCreate("élo"), "renommée : on la retrouve par son nom actuel")
        val other = persons.findOrCreate("Basile")!!
        assertNotEquals(elo, other)
        persons.delete(other)
        assertEquals(other, persons.findOrCreate("basile"), "rétablie")
    }
}
