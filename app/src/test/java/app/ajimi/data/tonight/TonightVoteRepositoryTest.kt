package app.ajimi.data.tonight

import app.ajimi.data.NoTransports
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.TonightVoteRepository
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.sync.SyncTransport
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.tonight.Candidate
import app.ajimi.domain.tonight.TonightVotes
import app.ajimi.sync.InMemorySyncBackend
import app.ajimi.ui.tonight.votesState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Le vote à deux pour ce soir (AJI-103), de bout en bout : chacun vote, la synchro réunit, les choix communs ressortent. */
@RunWith(RobolectricTestRunner::class)
class TonightVoteRepositoryTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val evening = LocalDateTime.of(2026, 12, 18, 19, 30)

    @AfterTest
    fun close() = phone.close()

    private fun folderOnly(folder: InMemorySyncBackend) = object : NoTransports() {
        override suspend fun current(notebook: NotebookStatus.Configured) = SyncTransport(folder, false, null)
    }

    private suspend fun join(on: TestNotebook, name: String) =
        on.session.put(EntityType.MEMBER, on.memberId, MemberEntity(on.memberId, name), MemberEntity.serializer())

    @Test
    fun `both phones see every choice, and the common one stands out`() = runTest {
        phone.start()
        join(phone, "Moi")
        val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
        val ids = listOf("Lu", "Ko", "Za", "Ki").associateWith {
            restaurants.save(null, RestaurantFields(it, "", "", "", null, emptyList(), "", ""))
        }
        val mine = TonightVoteRepository(phone.db.tonightVoteDao(), phone.session)
        listOf("Lu", "Za", "Ki").forEach { assertTrue(mine.toggle(ids.getValue(it), evening)) }
        assertFalse(mine.toggle(ids.getValue("Ko"), evening), "pas de quatrième choix")
        assertTrue(mine.toggle(ids.getValue("Ki"), evening), "retirer un choix reste possible")

        val folder = InMemorySyncBackend()
        assertTrue(phone.syncRunner(folderOnly(folder)).run())
        TestNotebook(phone.notebookId, UuidV7.generate()).use { other ->
            other.start()
            join(other, "Dana")
            assertTrue(other.syncRunner(folderOnly(folder)).run())
            val theirs = TonightVoteRepository(other.db.tonightVoteDao(), other.session)
            // Après 1 h du matin, c'est encore la même soirée.
            assertTrue(theirs.toggle(ids.getValue("Lu"), evening.plusHours(6)))
            assertTrue(theirs.toggle(ids.getValue("Ko"), evening.plusHours(6)))
            assertTrue(other.syncRunner(folderOnly(folder)).run())
        }
        assertTrue(phone.syncRunner(folderOnly(folder)).run())

        val votes = mine.observe(TonightVotes.evening(evening)).first()
        val candidates = ids.map { (name, id) -> Candidate(id, name, "", "", null, 0, null) }
        val names = phone.db.memberDao().observeActive().first().associate { it.id to it.name }
        val state = votesState(votes, candidates, names, phone.memberId)
        assertEquals(setOf(ids.getValue("Lu"), ids.getValue("Za")), state.mine)
        assertEquals("Lu", state.tally.first().name)
        assertTrue(state.tally.first().common)
        assertEquals(listOf(null, "Dana"), state.tally.first().voters)
        assertEquals(setOf("Za", "Ko"), state.tally.drop(1).map { it.name }.toSet())
        assertTrue(mine.observe(TonightVotes.evening(evening) + 1).first().isEmpty(), "le lendemain, on repart de zéro")
    }
}
