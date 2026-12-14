package app.ajimi.sync

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class InMemorySyncBackendTest {

    private fun envelope(id: String, author: String = "member-a") = SyncEnvelope(
        id = id,
        notebookId = "nb-1",
        authorId = author,
        hlc = "0000000000001-0000-$author",
        schemaVersion = 1,
        body = "{}",
    )

    @Test
    fun `both members see each other's entries`() = runTest {
        val shared = InMemorySyncBackend()
        shared.push(listOf(envelope("e1", "member-a")))
        shared.push(listOf(envelope("e2", "member-b")))

        val all = shared.pull(since = null)
        assertEquals(listOf("e1", "e2"), all.envelopes.map { it.id })
    }

    @Test
    fun `pull from a cursor only returns new entries`() = runTest {
        val shared = InMemorySyncBackend()
        shared.push(listOf(envelope("e1")))
        val first = shared.pull(since = null)

        shared.push(listOf(envelope("e2")))
        val next = shared.pull(since = first.cursor)

        assertEquals(listOf("e2"), next.envelopes.map { it.id })
        assertEquals(emptyList(), shared.pull(since = next.cursor).envelopes)
    }

    @Test
    fun `pushing the same entry twice does not duplicate it`() = runTest {
        val shared = InMemorySyncBackend()
        shared.push(listOf(envelope("e1")))
        shared.push(listOf(envelope("e1"), envelope("e2")))

        assertEquals(listOf("e1", "e2"), shared.pull(since = null).envelopes.map { it.id })
    }

    @Test
    fun `photos are stored by their SHA-256`() = runTest {
        val shared = InMemorySyncBackend()
        val bytes = "photo".encodeToByteArray()
        val hash = Sha256.of(bytes)

        shared.putPhoto(hash, bytes)

        assertContentEquals(bytes, shared.getPhoto(hash))
        assertNull(shared.getPhoto(Sha256.of("autre".encodeToByteArray())))
        assertEquals(setOf(hash), shared.photos())
        shared.deletePhoto(hash)
        assertEquals(emptySet(), shared.photos())
    }

    @Test
    fun `a photo whose hash does not match is refused`() = runTest {
        val shared = InMemorySyncBackend()
        val bytes = "photo".encodeToByteArray()

        assertFailsWith<IllegalArgumentException> {
            shared.putPhoto(Sha256.of("autre".encodeToByteArray()), bytes)
        }
        assertFailsWith<IllegalArgumentException> { shared.putPhoto("../../etc/passwd", bytes) }
    }
}
