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
import app.ajimi.domain.visit.VisitDate
import app.ajimi.domain.visit.VisitFields
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** La date d'une visite (AJI-175) : le jour, l'année seule ou rien, de la saisie jusqu'à la base. */
@OptIn(ExperimentalCoroutinesApi::class)
@SuppressLint("RestrictedApi")
@RunWith(RobolectricTestRunner::class)
class VisitDateTest {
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
    fun `a date is forgotten, narrowed to its year, then to its day, and forgotten again`() = runTest {
        val resto = resto()
        val form = form(resto)
        assertEquals(LocalDate.now().toEpochDay() to null, with(form.state.value.draft) { dateEpochDay to year }, "aujourd'hui par défaut")
        form.edit { it.copy(dateEpochDay = VisitDate.UNKNOWN) }
        val id = saved(form, resto).id

        val day = LocalDate.of(2022, 7, 14).toEpochDay()
        for ((newDay, newYear) in listOf(VisitDate.UNKNOWN to 2022, day to null, VisitDate.UNKNOWN to 2021, VisitDate.UNKNOWN to null)) {
            val again = form(resto, id)
            again.edit { it.copy(dateEpochDay = newDay, year = newYear) }
            val visit = saved(again, resto)
            assertEquals(newDay to newYear, visit.dateEpochDay to visit.visitYear)
            assertEquals(newDay to newYear, with(form(resto, id).state.value.draft) { dateEpochDay to year })
        }
    }

    @Test
    fun `a day given by a phone that does not know the year wins`() = runTest {
        val resto = resto()
        val id = visits.save(null, resto, VisitFields(VisitDate.UNKNOWN, null, "", year = 2022))
        phone.session.patch(EntityType.VISIT, id, mapOf("dateEpochDay" to JsonPrimitive(20_000)))
        assertEquals(20_000L to null, with(form(resto, id).state.value.draft) { dateEpochDay to year })
        assertEquals(20_000L, phone.db.restaurantDao().observeSummaries().first().single().lastVisitEpochDay)
    }

    @Test
    fun `visits are in order, the year alone after the days of that year and the unknown last`() = runTest {
        val resto = resto()
        fun day(y: Int, m: Int) = LocalDate.of(y, m, 1).toEpochDay()
        val whens = listOf(
            VisitDate.UNKNOWN to null,
            VisitDate.UNKNOWN to 2025,
            day(2024, 5) to null,
            day(2025, 2) to null,
            day(2026, 1) to null,
        )
        whens.forEach { (day, year) -> visits.save(null, resto, VisitFields(day, null, "", year = year)) }
        val shown = phone.db.visitDao().observeForRestaurant(resto).first().map { it.dateEpochDay to it.visitYear }
        assertEquals(listOf(whens[4], whens[3], whens[1], whens[2], whens[0]), shown)
        // « Y êtes-vous allés ? » : une année seule ne répond pas pour un jour précis.
        assertEquals(day(2026, 1), phone.db.visitDao().lastVisitDay(resto))
    }

    @Test
    fun `the year alone is the end of that year for the last visit`() = runTest {
        val resto = resto()
        visits.save(null, resto, VisitFields(VisitDate.UNKNOWN, null, "", year = 1960))
        val last = phone.db.restaurantDao().observeSummaries().first().single().lastVisitEpochDay
        assertEquals(LocalDate.of(1960, 12, 31).toEpochDay(), last)
        assertNull(phone.db.visitDao().lastVisitDay(resto))
    }
}
