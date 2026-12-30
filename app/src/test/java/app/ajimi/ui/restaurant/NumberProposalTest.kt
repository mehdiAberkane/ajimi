package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import app.ajimi.data.CuisineRepository
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ShareInbox
import app.ajimi.data.TestNotebook
import app.ajimi.data.geo.AddressSearch
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.places.GooglePlaceLoader
import app.ajimi.data.places.GooglePlaces
import app.ajimi.domain.geo.NumberProposal
import app.ajimi.domain.journal.UuidV7
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le numéro de rue qu'OpenStreetMap n'a pas (AJI-173) : proposé, jamais écrit d'office. Restos et adresses inventés. */
@RunWith(RobolectricTestRunner::class)
class NumberProposalTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val inbox = ShareInbox()
    private val asked = mutableListOf<String>()

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    private val noNumber = """{"road":"Rue Inventée","postcode":"69001","city":"Lyon"}"""
    private val nextDoor = """{"lat":"45.7601","lon":"4.84","address":{"house_number":"19","road":"Rue Inventée"}}"""

    /** @param nearest la réponse à « l'adresse la plus proche », `null` sans réseau. */
    private fun form(address: String = noNumber, nearest: String? = nextDoor, results: Int = 1) = RestaurantEditViewModel(
        SavedStateHandle(mapOf("id" to null, "fromShare" to false)),
        restaurants,
        CuisineRepository(phone.db.cuisineDao(), phone.session),
        inbox,
        AddressSearch({ url, _, _ ->
            asked += url
            when {
                "/reverse" in url -> nearest ?: throw IOException()
                asked.size < results -> "[]"
                else -> """[{"lat":"45.76","lon":"4.84","name":"Takara","display_name":"Takara","address":$address}]"""
            }
        }) { asked.size * 2_000L },
        CurrentLocation(RuntimeEnvironment.getApplication()),
        GooglePlaceLoader(GooglePlaces({ _, _, _ -> error("aucun appel à Google") }, null)) { null },
    )

    private suspend fun RestaurantEditViewModel.pick(query: String) {
        openSearch()
        searchQuery(query)
        search()
        choose(state.first { it.search?.results != null }.search!!.results!!.first())
    }

    private val RestaurantEditViewModel.shown get() = state.value.let { it.draft.address to it.number }

    @Test
    fun `the number next door is proposed, and added only once accepted`() = runTest {
        phone.start()
        val form = form()
        form.pick("Takara Lyon")
        assertEquals("Rue Inventée, 69001 Lyon" to NumberProposal("19", typed = false), form.shown)
        assertEquals(2, asked.size)
        assertTrue("lat=45.76&lon=4.84" in asked.last(), "la position du resto")
        form.acceptNumber()
        assertEquals("19 Rue Inventée, 69001 Lyon" to null, form.shown)

        form.pick("Takara Lyon")
        form.refuseNumber()
        assertEquals("Rue Inventée, 69001 Lyon" to null, form.shown)
    }

    @Test
    fun `a known number asks nothing more`() = runTest {
        phone.start()
        val form = form("""{"house_number":"3","road":"Rue Inventée"}""")
        form.pick("Takara Lyon")
        assertEquals("3 Rue Inventée" to null, form.shown)
        assertEquals(1, asked.size)
    }

    @Test
    fun `another street, too far or no answer propose nothing`() = runTest {
        phone.start()
        listOf(
            nextDoor.replace("Inventée", "Fictive"),
            nextDoor.replace("45.7601", "45.77"),
            """{"error":"rien"}""",
            "<html>",
            null,
        ).forEach {
            val form = form(nearest = it)
            form.pick("Takara Lyon")
            assertEquals("Rue Inventée, 69001 Lyon" to null, form.shown, "$it")
        }
    }

    @Test
    fun `the number of the search is proposed without another request`() = runTest {
        phone.start()
        val form = form(results = 2)
        form.openSearch()
        form.searchQuery("Takara 21 rue Inventée Lyon")
        form.search()
        val search = form.state.first { it.search?.results != null }.search!!
        assertEquals(listOf("Takara 21 rue Inventée Lyon", "Takara rue Inventée Lyon"), search.searched)
        form.choose(search.results!!.single())
        assertEquals(NumberProposal("21", typed = true), form.state.value.number)
        assertEquals(2, asked.size)
    }

    @Test
    fun `three requests at most for a search`() = runTest {
        phone.start()
        val form = form(results = 3)
        form.pick("Takara 21 rue Fictive Lyon")
        assertNull(form.state.value.number)
        assertEquals(3, asked.size)
    }

    @Test
    fun `an address typed since then drops the number`() = runTest {
        phone.start()
        val form = form()
        form.pick("Takara Lyon")
        form.edit { it.copy(note = "Le midi") }
        assertEquals("19", form.state.value.number?.number)
        form.edit { it.copy(address = "2 rue Inventée") }
        assertNull(form.state.value.number)
        form.acceptNumber()
        assertEquals("2 rue Inventée", form.state.value.draft.address)
    }
}
