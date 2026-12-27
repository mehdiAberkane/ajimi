package app.ajimi.domain.backup

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoBackupTest {
    private val day = 24 * 60 * 60 * 1000L
    private val now = 1_000 * day

    private fun name(phone: String, dayOfMonth: Int) = AutoBackup.fileName(phone, LocalDateTime.of(2026, 12, dayOfMonth, 3, 4, 5))

    @Test
    fun `one backup a week, even if the check comes a little early`() {
        assertTrue(AutoBackup.isDue(null, now))
        assertFalse(AutoBackup.isDue(now - 6 * day, now))
        assertTrue(AutoBackup.isDue(now - 7 * day + 60_000, now))
        assertTrue(AutoBackup.isDue(now + day, now), "l'horloge a reculé")
    }

    @Test
    fun `late after fifteen days without a success`() {
        assertFalse(AutoBackup.isLate(now - 15 * day, 0, now))
        assertTrue(AutoBackup.isLate(now - 15 * day - 1, 0, now))
        assertFalse(AutoBackup.isLate(null, now - day, now))
        assertTrue(AutoBackup.isLate(null, now - 16 * day, now))
    }

    @Test
    fun `three are kept, and nothing of someone else is touched`() {
        assertEquals("ajimi-auto-ab12-2026-12-05-030405.ajimi", name("ab12", 5))
        val mine = (1..5).map { name("ab12", it) }
        val foreign = listOf(
            name("cd34", 1),
            "ajimi-sauvegarde-2026-12-01.ajimi",
            "ajimi-auto-ab12-vacances.ajimi",
            name("cd34", 2) + AutoBackup.PARTIAL,
            "photo.jpg",
        )
        assertEquals(listOf(name("ab12", 2), name("ab12", 1)), AutoBackup.toDelete((mine + foreign).shuffled(), "ab12", mine.last()))
        assertEquals(emptyList(), AutoBackup.toDelete(mine.takeLast(3) + foreign, "ab12", mine.last()))
    }

    @Test
    fun `the one just written stays, even dated before the others`() {
        val names = (1..5).map { name("ab12", it) }
        assertEquals(listOf(names[2], names[1]), AutoBackup.toDelete(names, "ab12", written = names[0]))
    }

    @Test
    fun `a file left half written goes away`() {
        val partial = name("ab12", 3) + AutoBackup.PARTIAL
        assertEquals(listOf(partial), AutoBackup.toDelete(listOf(partial, name("ab12", 4)), "ab12", name("ab12", 4)))
    }
}
