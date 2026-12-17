package app.ajimi.domain.notebook

import app.ajimi.domain.journal.UuidV7
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class InvitationTest {

    private val id = UuidV7.generate()
    private val firebase =
        FirebaseInvitation(UuidV7.generate(), "c".repeat(22), "k".repeat(43), "demo-ajimi", "cle-de-test-0123456789", false)
    private val online = Invitation(id, firebase)

    @Test
    fun `a link round-trips`() {
        assertEquals(Invitation(id), Invitation.parse(Invitation(id).link()))
        assertEquals(online, Invitation.parse(online.link()))
        assertEquals("1", online.copy(firebase = firebase.copy(newMember = true)).link().substringAfter("&new="))
        assertEquals(firebase.copy(newMember = true), Invitation.parse(online.link() + "&new=1")?.firebase)
    }

    @Test
    fun `an altered online invitation is refused whole`() {
        val link = online.link()
        assertNull(Invitation.parse(link.substringBeforeLast("&api=")), "coupée")
        assertNull(Invitation.parse(link + "&x=1"))
        assertNull(Invitation.parse(link + "&new=0"))
        assertNull(Invitation.parse(link + "&code=" + firebase.code), "en double")
        assertNull(Invitation.parse(link.replace(firebase.memberId, "quelqu-un")))
        assertNull(Invitation.parse(link.replace("&code=", "&code=../")))
        assertNull(Invitation.parse(link.replace(firebase.key, firebase.key.dropLast(1))))
        assertNull(Invitation.parse(link.replace("demo-ajimi", "demo.example/x")))
        assertNull(Invitation.parse(link.replace("&api=", "&api=é")))
        assertNull(Invitation.parse(link.removePrefix("ajimi://join?notebook=")))
        assertNull(Invitation.parse(link + "a".repeat(600)))
    }

    @Test
    fun `an invitation never prints what gives access`() {
        assertFalse(firebase.key in "$online $firebase")
        assertFalse(firebase.code in "$online $firebase")
    }

    @Test
    fun `the bare id and surrounding spaces are accepted`() {
        assertEquals(Invitation(id), Invitation.parse("  $id\n"))
        assertEquals(Invitation(id), Invitation.parse(id.uppercase()))
    }

    @Test
    fun `anything else is refused`() {
        assertNull(Invitation.parse(""))
        assertNull(Invitation.parse("ajimi://join?notebook=pas-un-id"))
        assertNull(Invitation.parse("https://evil.example/?notebook=$id"))
        assertNull(Invitation.parse("ajimi://join?notebook=$id&x=1"))
        assertFailsWith<IllegalArgumentException> { Invitation("../etc") }
    }

    @Test
    fun `member names are cleaned and bounded`() {
        assertEquals("Sarah B", MemberName.clean("  Sarah   B "))
        assertNull(MemberName.clean("   "))
        assertNull(MemberName.clean("x".repeat(41)))
        assertNull(MemberName.clean("a\u0000b"))
    }
}
