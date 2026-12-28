package app.ajimi.ui.notebook

import app.ajimi.data.local.MemberEntity
import app.ajimi.data.sync.NotebookDevices
import app.ajimi.sync.firebase.Device
import java.time.Duration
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

    private val now = Instant.parse("2026-12-28T12:00:00Z")

    private fun daysAgo(days: Long) = now - Duration.ofDays(days)

    private fun rows(vararg devices: Device) =
        memberDevices(NotebookDevices("a1", owner = true, devices.toList()), members, "a", now).flatMap { it.devices }

    @Test
    fun `the phone furthest behind holds the clean-up back`() {
        val rows = rows(
            Device("a1", "a", daysAgo(100), daysAgo(0)),
            Device("b1", "b", daysAgo(100), daysAgo(40)),
            Device("b2", "b", daysAgo(100), daysAgo(35)),
        )
        assertEquals(listOf("b1"), rows.filter { it.holdsBack }.map { it.uid })
        assertEquals(listOf("b1", "b2"), rows.filter { it.silent }.map { it.uid })
    }

    @Test
    fun `phones that never said how far they read hold it back before any other`() {
        val rows =
            rows(Device("a1", "a", daysAgo(100), daysAgo(0)), Device("b1", "b", daysAgo(50)), Device("b2", "b", daysAgo(100), daysAgo(40)))
        assertEquals(listOf("b1"), rows.filter { it.holdsBack }.map { it.uid })
        assertEquals(listOf("b1", "b2"), rows.filter { it.silent }.map { it.uid })
    }

    @Test
    fun `an ordinary delay or a phone just added is nothing to talk about`() {
        val rows =
            rows(Device("a1", "a", daysAgo(100), daysAgo(0)), Device("b1", "b", daysAgo(100), daysAgo(1)), Device("c1", "c", daysAgo(0)))
        assertEquals(emptyList(), rows.filter { it.holdsBack || it.silent })
    }

    @Test
    fun `the phone in hand is never called silent`() {
        val mine = rows(Device("a1", "a", daysAgo(100), daysAgo(60))).single()
        assertEquals(true to false, mine.holdsBack to mine.silent)
    }
}
