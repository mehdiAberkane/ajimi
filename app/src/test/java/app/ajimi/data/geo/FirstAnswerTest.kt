package app.ajimi.data.geo

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tous les fournisseurs de position sont interrogés ensemble (AJI-107). */
class FirstAnswerTest {
    @Test
    fun `the first provider that answers wins, the others are stopped`() = runTest {
        val stopped = CompletableDeferred<Unit>()
        val found = firstAnswer(listOf("fused", "network", "gps")) { provider ->
            when (provider) {
                "gps" -> {
                    delay(1_000)
                    "Paris"
                }
                "fused" -> try {
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
                else -> null
            }
        }
        assertEquals("Paris", found)
        assertTrue(stopped.isCompleted)
    }

    @Test
    fun `nothing found when no provider answers`() = runTest {
        assertNull(firstAnswer<String>(listOf("fused", "gps")) { null })
        assertNull(firstAnswer<String>(emptyList()) { "jamais" })
    }
}
