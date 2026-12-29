package app.ajimi.domain.visit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BillTest {
    @Test
    fun `everyone pays the same share, and the shares cover the bill`() {
        assertEquals(2_000, Bill.share(4_000, 2, invited = false))
        assertEquals(334, Bill.share(1_000, 3, invited = false))
        assertEquals(1, Bill.share(1, 50, invited = false))
    }

    @Test
    fun `nothing to share without a price or company, or when someone invited`() {
        assertNull(Bill.share(null, 2, invited = false))
        assertNull(Bill.share(0, 2, invited = false))
        assertNull(Bill.share(4_000, 1, invited = false))
        assertNull(Bill.share(4_000, null, invited = false))
        assertNull(Bill.share(4_000, 2, invited = true))
        // Une valeur déjà en base, hors de ce que l'app écrit.
        assertNull(Bill.share(4_000, 0, invited = false))
        assertNull(Bill.share(4_000, Int.MAX_VALUE, invited = false))
    }

    @Test
    fun `invitations are counted for each one, the most generous first`() {
        val names = mapOf("me" to "Alex", "m2" to "Sam", "person:emile" to "Émile", "person:zoe" to "Zoé")
        val invitedBy = listOf("me", "", "person:zoe", "me", "person:emile", "", "parti", "supprimée", "m2")
        assertEquals(
            listOf(
                InvitationCount("", mine = false, times = 2),
                InvitationCount("Alex", mine = true, times = 2),
                InvitationCount("Émile", mine = false, times = 1),
                InvitationCount("Sam", mine = false, times = 1),
                InvitationCount("Zoé", mine = false, times = 1),
            ),
            Invitations.tally(invitedBy, names, "me"),
        )
        assertEquals(emptyList(), Invitations.tally(listOf("", ""), names, "me"))
    }
}
