package app.ajimi.data.geo

import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AddressSearchTest {

    @Test
    fun `requests are spaced by at least a second`() = runTest {
        val times = mutableListOf<Long>()
        val search = AddressSearch({ _, _, _ ->
            times += currentTime
            "[]"
        }, { currentTime })
        repeat(3) { search.search("Chez Lu") }
        assertEquals(3, times.size)
        assertTrue(times.zipWithNext().all { (a, b) -> b - a >= 1_100 })
    }

    @Test
    fun `failures are reported, not thrown`() = runTest {
        assertIs<AddressResult.Unavailable>(AddressSearch({ _, _, _ -> throw IOException() }, { currentTime }).search("Lu"))
        assertIs<AddressResult.Unavailable>(AddressSearch({ _, _, _ -> "<html>" }, { currentTime }).search("Lu"))
        assertIs<AddressResult.InvalidQuery>(AddressSearch({ _, _, _ -> "[]" }, { currentTime }).search(" "))
    }

    @Test
    fun `only the query and a generic user agent are sent`() = runTest {
        var sentUrl = ""
        var sentAgent = ""
        AddressSearch({ url, agent, _ ->
            sentUrl = url
            sentAgent = agent
            "[]"
        }, { currentTime }).search("Chez Lu")
        assertTrue(sentUrl.endsWith("q=Chez+Lu"))
        assertEquals("Ajimi-Android", sentAgent)
    }
}
