package app.ajimi.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Sha256Test {

    @Test
    fun `known digest of an empty input`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.of(ByteArray(0)),
        )
    }

    @Test
    fun `only lowercase 64 hex characters are valid`() {
        assertTrue(Sha256.isValid("a".repeat(64)))
        assertFalse(Sha256.isValid("A".repeat(64)))
        assertFalse(Sha256.isValid("a".repeat(63)))
        assertFalse(Sha256.isValid("g".repeat(64)))
        assertFalse(Sha256.isValid("../" + "a".repeat(61)))
    }
}
