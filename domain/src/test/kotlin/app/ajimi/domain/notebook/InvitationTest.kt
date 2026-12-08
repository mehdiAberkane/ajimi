package app.ajimi.domain.notebook

import app.ajimi.domain.journal.UuidV7
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class InvitationTest {

    private val id = UuidV7.generate()

    @Test
    fun `a link round-trips`() {
        assertEquals(id, Invitation.parse(Invitation.link(id)))
    }

    @Test
    fun `the bare id and surrounding spaces are accepted`() {
        assertEquals(id, Invitation.parse("  $id\n"))
        assertEquals(id, Invitation.parse(id.uppercase()))
    }

    @Test
    fun `anything else is refused`() {
        assertNull(Invitation.parse(""))
        assertNull(Invitation.parse("ajimi://join?notebook=pas-un-id"))
        assertNull(Invitation.parse("https://evil.example/?notebook=$id"))
        assertNull(Invitation.parse("ajimi://join?notebook=$id&x=1"))
        assertFailsWith<IllegalArgumentException> { Invitation.link("../etc") }
    }

    @Test
    fun `member names are cleaned and bounded`() {
        assertEquals("Sarah B", MemberName.clean("  Sarah   B "))
        assertNull(MemberName.clean("   "))
        assertNull(MemberName.clean("x".repeat(41)))
        assertNull(MemberName.clean("a\u0000b"))
    }
}
