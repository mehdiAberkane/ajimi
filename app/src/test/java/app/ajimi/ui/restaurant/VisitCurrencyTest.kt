package app.ajimi.ui.restaurant

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class VisitCurrencyTest {
    @Test
    @Config(qualifiers = "fr")
    fun `currencies are named in French`() = assertEquals("Yen japonais (JPY)", currencyName("JPY"))

    @Test
    @Config(qualifiers = "en-rUS")
    fun `currencies are named in English, and an unknown code stays as it is`() {
        assertEquals("Japanese Yen (JPY)", currencyName("JPY"))
        assertEquals("Q1", currencyName("Q1"))
    }
}
