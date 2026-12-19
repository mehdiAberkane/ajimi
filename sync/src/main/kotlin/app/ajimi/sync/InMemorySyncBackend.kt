package app.ajimi.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Transport en mémoire : la référence du contrat de [SyncBackend] pour les tests
 * (deux téléphones simulés partagent la même instance). Jamais utilisé dans l'app livrée.
 */
class InMemorySyncBackend : SyncBackend {
    private val mutex = Mutex()
    private val log = mutableListOf<SyncEnvelope>()
    private val ids = mutableSetOf<String>()
    private val photos = mutableMapOf<String, ByteArray>()

    override suspend fun push(envelopes: List<SyncEnvelope>): Set<String> = mutex.withLock {
        envelopes.forEach { if (ids.add(it.id)) log += it }
        emptySet()
    }

    override suspend fun pull(since: SyncCursor?): PullResult = pull(since, Int.MAX_VALUE)

    override suspend fun pull(since: SyncCursor?, max: Int): PullResult = mutex.withLock {
        val from = since?.value?.toIntOrNull()?.coerceIn(0, log.size) ?: 0
        val to = (from.toLong() + max.coerceAtLeast(1)).coerceAtMost(log.size.toLong()).toInt()
        PullResult(envelopes = log.subList(from, to).toList(), cursor = SyncCursor(to.toString()), more = to < log.size)
    }

    override suspend fun putPhoto(sha256: String, bytes: ByteArray) {
        Sha256.requireMatches(sha256, bytes)
        mutex.withLock { photos.getOrPut(sha256) { bytes.copyOf() } }
    }

    override suspend fun getPhoto(sha256: String): ByteArray? = mutex.withLock { photos[sha256]?.copyOf() }

    override suspend fun photos(): Set<String> = mutex.withLock { photos.keys.toSet() }

    override suspend fun deletePhoto(sha256: String): Unit = mutex.withLock { photos.remove(sha256) }
}
