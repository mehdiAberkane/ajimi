package app.ajimi.ui.restaurant

import androidx.lifecycle.SavedStateHandle
import app.ajimi.data.CuisineRepository
import app.ajimi.data.RestaurantRepository
import app.ajimi.data.ShareInbox
import app.ajimi.data.TestNotebook
import app.ajimi.data.geo.AddressSearch
import app.ajimi.data.geo.CurrentLocation
import app.ajimi.data.places.GoogleInfo
import app.ajimi.data.places.GooglePlaceLoader
import app.ajimi.data.places.GooglePlaces
import app.ajimi.data.places.PlacesReply
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.restaurant.SharedPlace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** « Depuis Google Maps » (AJI-171) : un lien, un identifiant ou un nom remplissent la fiche, sans rien enregistrer. */
@RunWith(RobolectricTestRunner::class)
class AddFromGoogleTest {
    private val phone = TestNotebook(UuidV7.generate(), UuidV7.generate())
    private val restaurants = RestaurantRepository(phone.db.restaurantDao(), phone.session)
    private val inbox = ShareInbox()
    private val asked = mutableListOf<String>()
    private val placeId = "ChIJinvente0001abcdefghijkl"
    private val link = "https://maps.app.goo.gl/AbCdEf123"

    @BeforeTest
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun close() {
        Dispatchers.resetMain()
        phone.close()
    }

    private fun form(key: String? = null, fromShare: Boolean = false) = RestaurantEditViewModel(
        SavedStateHandle(mapOf("id" to null, "fromShare" to fromShare)),
        restaurants,
        CuisineRepository(phone.db.cuisineDao(), phone.session),
        inbox,
        AddressSearch({ url, _, _ ->
            asked += url
            """[{"lat":"45.76","lon":"4.84","name":"Takara","display_name":"Takara, 1 rue Inventée, Lyon"}]"""
        }) { 0L },
        CurrentLocation(RuntimeEnvironment.getApplication()),
        GooglePlaceLoader(
            GooglePlaces(
                { url, _, _ ->
                    asked += url
                    val body = if ("resolveMapsUrls" in url) {
                        """{"entities":[{"place":"places/$placeId"}]}"""
                    } else {
                        """{"displayName":{"text":"Selon Google"},"formattedAddress":"2 rue Google"}"""
                    }
                    PlacesReply(200, body)
                },
                null,
            ),
        ) { key },
    )

    private fun RestaurantEditViewModel.give(text: String) {
        openGoogle()
        searchQuery(text)
        search()
    }

    private suspend fun RestaurantEditViewModel.saved() = CompletableDeferred<String>().let { done ->
        save { done.complete(it) }
        restaurants.get(done.await())!!
    }

    @Test
    fun `without a key a link fills the page and nothing is sent`() = runTest {
        phone.start()
        val form = form()
        form.edit { it.copy(note = "Vu hier") }
        form.give("Takara\n1 rue Inventée\n$link")
        val draft = form.state.value.draft
        assertEquals(
            listOf("Takara", "1 rue Inventée", link, "Vu hier", ""),
            with(draft) {
                listOf(name, address, sourceUrl, note, placeId)
            },
        )
        assertNull(form.state.value.search)
        assertTrue(asked.isEmpty())
        assertTrue(restaurants.names().isEmpty(), "rien avant « Enregistrer »")
        assertEquals("Takara", form.saved().name)
    }

    @Test
    fun `with a key the link also gives its identifier, and only that is kept`() = runTest {
        phone.start()
        val form = form(key = "clé")
        form.give(link)
        val info = assertIs<GoogleInfo.Loaded>(form.state.first { it.google is GoogleInfo.Loaded }.google).info
        assertEquals("Selon Google", info.name)
        assertEquals("" to "", form.state.value.draft.let { it.name to it.address })
        form.edit { it.copy(name = "Takara") }
        val saved = form.saved()
        assertEquals(listOf("Takara", "", link, placeId), with(saved) { listOf(name, address, sourceUrl, this.placeId) })
    }

    @Test
    fun `another link forgets the identifier of the first`() = runTest {
        phone.start()
        val form = form(key = "clé")
        form.give("Takara $link")
        form.state.first { it.draft.placeId == placeId }
        assertEquals(1, asked.size, "le nom est connu : pas d'appel compté")
        form.edit { it.copy(note = "Bien") }
        assertEquals(placeId, form.state.value.draft.placeId)
        form.edit { it.copy(sourceUrl = "https://exemple.fr") }
        assertEquals("", form.state.value.draft.placeId)
    }

    @Test
    fun `a share gets its identifier too, without looking like something typed`() = runTest {
        phone.start()
        inbox.offer(SharedPlace(name = "Takara", url = link))
        val form = form(key = "clé", fromShare = true)
        form.state.first { it.draft.placeId == placeId }
        assertFalse(form.changed)
    }

    @Test
    fun `an identifier alone needs a key, and says so`() = runTest {
        phone.start()
        val without = form()
        without.give(placeId)
        assertTrue(without.state.first { it.search?.busy == false }.search!!.needsKey)
        without.searchQuery("Takara")
        assertFalse(without.state.value.search!!.needsKey)
        assertTrue(asked.isEmpty())

        val form = form(key = "clé")
        form.give(placeId)
        form.state.first { it.google is GoogleInfo.Loaded }
        assertEquals(placeId, form.state.value.draft.placeId)
        assertNull(form.state.value.search)
    }

    @Test
    fun `a name is looked up in openstreetmap, even with a key`() = runTest {
        phone.start()
        val form = form(key = "clé")
        form.give("Takara Lyon")
        val place = form.state.first { it.search?.results != null }.search!!.results!!.single()
        form.choose(place)
        assertEquals(listOf("Takara", 45.76), with(form.state.value.draft) { listOf(name, latitude) })
        assertTrue(asked.single().startsWith("https://nominatim.openstreetmap.org/"))
    }

    @Test
    fun `a place already in the notebook is announced`() = runTest {
        phone.start()
        val first = form()
        first.give("Takara $link")
        val id = first.saved().id
        val form = form()
        form.give("Un autre nom $link")
        assertEquals(AlreadyThere(id, "Takara", sure = true), form.alreadyThere.first { it != null })
        form.edit { it.copy(sourceUrl = "", name = "takara") }
        assertEquals(AlreadyThere(id, "Takara", sure = false), form.alreadyThere.first { it?.sure == false })
        form.edit { it.copy(name = "Chez Lu") }
        assertNull(form.alreadyThere.first { it == null })
    }
}
