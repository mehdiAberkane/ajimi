package app.ajimi.ui.restaurant

import android.annotation.SuppressLint
import androidx.lifecycle.SavedStateHandle
import app.ajimi.data.DishWishRepository
import app.ajimi.data.PersonRepository
import app.ajimi.data.RatingWriter
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.TestNotebook
import app.ajimi.data.VisitRepository
import app.ajimi.data.local.MemberEntity
import app.ajimi.data.local.VisitEntity
import app.ajimi.data.receipt.ReceiptReader
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.RestaurantFields
import app.ajimi.domain.visit.Foreign
import app.ajimi.domain.visit.InvitationCount
import app.ajimi.domain.visit.VisitFields
import app.ajimi.ui.stats.statsState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** L'addition d'une visite (AJI-102) : de la saisie jusqu'à la base et aux statistiques. */
@OptIn(ExperimentalCoroutinesApi::class)
@SuppressLint("RestrictedApi")
@RunWith(RobolectricTestRunner::class)
class VisitBillTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val visits = VisitRepository(phone.db.visitDao(), phone.session, RatingWriter(phone.db.visitDao(), phone.session))
    private val persons = PersonRepository(phone.db.personDao(), phone.session)
    private val wishes = DishWishRepository(phone.db.dishWishDao(), phone.session)

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    /** Un carnet où je suis seul, avec un resto. */
    private suspend fun resto(): String {
        phone.start()
        phone.session.put(EntityType.MEMBER, phone.memberId, MemberEntity(phone.memberId, "Alex"), MemberEntity.serializer())
        return RestaurantRepository(phone.db.restaurantDao(), phone.session)
            .save(null, RestaurantFields("Chez Lu", "", "", "", null, emptyList(), "", ""))
    }

    private suspend fun form(resto: String, visit: String? = null) = VisitEditViewModel(
        SavedStateHandle(mapOf("restaurantId" to resto, "visitId" to visit)),
        visits,
        persons,
        ReceiptReader(RuntimeEnvironment.getApplication()),
        wishes,
        phone.db.memberDao(),
    ).also { form -> form.state.first { it.loaded && it.members.isNotEmpty() } }

    private suspend fun saved(form: VisitEditViewModel, resto: String): VisitEntity {
        val done = CompletableDeferred<Unit>()
        form.save({ done.complete(Unit) })
        done.await()
        return phone.db.visitDao().observeForRestaurant(resto).first().single()
    }

    @Test
    fun `the table counts the members and the people present, until told otherwise`() = runTest {
        val resto = resto()
        val form = form(resto)
        assertEquals(1, form.state.value.tableSize)
        form.addPerson("Camille")
        form.addPerson("Zoé")
        assertEquals(3, form.state.value.tableSize)
        form.party(5)
        form.addPerson("camille")
        assertEquals(5, form.state.value.tableSize, "déjà là")
        form.removePerson("Zoé")
        assertEquals(4, form.state.value.tableSize)
        form.edit { it.copy(price = "40") }
        val visit = saved(form, resto)
        assertEquals(4, visit.partySize)
        assertEquals("", visit.invitedBy)
    }

    @Test
    fun `without a price, no number is invented`() = runTest {
        val resto = resto()
        assertNull(saved(form(resto), resto).partySize)
    }

    @Test
    fun `someone new can have invited, is found again, and is counted`() = runTest {
        val resto = resto()
        val form = form(resto)
        form.addPerson("Camille")
        form.inviter(Inviter(person = "Camille"))
        val visit = saved(form, resto)
        assertEquals("person:camille", visit.invitedBy)

        val again = form(resto, visit.id)
        assertEquals(Inviter(person = "Camille"), again.state.value.inviter)
        val stats = statsState(
            phone.db.visitDao().observeAllForStats().first(),
            emptyList(),
            phone.db.memberDao().observeActive().first(),
            visits.me(),
            LocalDate.now(),
            persons = phone.db.personDao().observeNames().first(),
        )
        assertEquals(listOf(InvitationCount("Camille", mine = false, times = 1)), stats.invitations)

        // Retirée de la table, elle n'a plus invité.
        again.removePerson("Camille")
        assertNull(again.state.value.inviter)
        assertEquals("", saved(again, resto).invitedBy)
    }

    @Test
    fun `a former member who invited stays chosen`() = runTest {
        val resto = resto()
        val visit = visits.save(null, resto, VisitFields(20_000, null, "", invitedBy = "ancien-membre"))
        val form = form(resto, visit)
        val choices = inviterChoices(form.state.value.members, form.state.value.people, form.state.value.inviter)
        assertEquals(InviterChoice(Inviter(id = "ancien-membre"), ""), choices.last())
        assertEquals("ancien-membre", saved(form, resto).invitedBy)
    }

    @Test
    fun `a dinner in yen is shown in yen and counted in euros, and its rate comes back next time`() = runTest {
        val resto = resto()
        val first = form(resto)
        first.edit { it.copy(price = "12000") }
        first.currency("JPY")
        first.edit { it.copy(rate = "160") }
        val visit = saved(first, resto)
        assertEquals(7500L, visit.pricePaidCents)
        assertEquals(Foreign("JPY", 12_000_00, 160.0), visit.foreign)

        val again = form(resto, visit.id)
        assertEquals(listOf("12000", "JPY", "160"), again.state.value.draft.run { listOf(price, currency, rate) })
        val next = form(resto)
        next.currency("JPY")
        assertEquals("160", next.state.first { it.draft.rate.isNotEmpty() }.draft.rate)

        again.currency("")
        again.edit { it.copy(price = "75") }
        assertNull(saved(again, resto).foreign, "revenue en euros")
    }
}
