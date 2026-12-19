package app.ajimi.ui.notebook

import app.ajimi.data.local.MemberEntity
import app.ajimi.data.sync.NotebookDevices
import app.ajimi.sync.firebase.Device
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MemberDevicesTest {
    private val members = listOf(MemberEntity("a", "Aki"), MemberEntity("b", "Basile"), MemberEntity("c", "Chloé"))
    private val devices = listOf("a1" to "a", "b1" to "b", "b2" to "b", "x1" to "x").map { Device(it.first, it.second, Instant.EPOCH) }

    @Test
    fun `the owner manages every phone but the one in hand`() {
        val rows = memberDevices(NotebookDevices("a1", owner = true, devices), members, "a")
        assertEquals(listOf("a", "b", "c", "x"), rows.map { it.memberId })
        assertNull(rows.last().name)
        assertEquals(4, rows.count { it.canInvite })
        assertEquals(setOf("b1", "b2", "x1"), rows.flatMap { it.devices }.filter { it.removable }.map { it.uid }.toSet())
        assertEquals(listOf("b", "c", "x"), rows.filter { it.removable }.map { it.memberId }, "tout le monde sauf lui-même")
    }

    @Test
    fun `a removed member is gone from the list`() {
        val rows = memberDevices(NotebookDevices("a1", owner = true, devices, removed = setOf("b")), members, "a")
        assertEquals(listOf("a", "c", "x"), rows.map { it.memberId })
    }

    @Test
    fun `a member manages their own phones only`() {
        val rows = memberDevices(NotebookDevices("b1", owner = false, devices), members, "b")
        assertEquals("b", rows.first().memberId)
        assertEquals(listOf("b"), rows.filter { it.canInvite }.map { it.memberId })
        assertEquals(listOf("b2"), rows.flatMap { it.devices }.filter { it.removable }.map { it.uid })
        assertEquals(listOf("b1"), rows.flatMap { it.devices }.filter { it.isMe }.map { it.uid })
        assertEquals(emptyList(), rows.filter { it.removable })
    }
}
