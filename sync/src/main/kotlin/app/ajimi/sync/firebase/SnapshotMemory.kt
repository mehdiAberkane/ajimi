package app.ajimi.sync.firebase

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Ce que ce téléphone retient des instantanés du carnet en ligne (AJI-117) : ceux dont il a commencé l'envoi sans savoir
 * s'il a abouti, et la taille de celui en cours. Des morceaux sans fiche ne se retrouvent pas en ligne : sans cette note,
 * ils prendraient de la place pour toujours.
 */
class SnapshotMemory(private val store: TextStore) {
    @Serializable
    private data class Saved(val started: Set<String> = emptySet(), val current: String? = null, val parts: Int = 0)

    private suspend fun load(): Saved =
        store.load()?.let { text -> runCatching { json.decodeFromString(Saved.serializer(), text) }.getOrNull() } ?: Saved()

    private suspend fun save(saved: Saved) = store.save(json.encodeToString(Saved.serializer(), saved))

    /** Les instantanés dont des morceaux sont peut-être restés en ligne. */
    suspend fun started(): Set<String> = load().started

    /** À noter avant d'envoyer le premier morceau. */
    internal suspend fun start(id: String) = load().let { save(it.copy(started = it.started + id)) }

    /** Publié, ou effacé en entier. */
    internal suspend fun finish(id: String) = load().let { if (id in it.started) save(it.copy(started = it.started - id)) }

    /** Le nombre de morceaux de l'instantané [id], ou `null` s'il n'a pas encore été demandé. */
    internal suspend fun parts(id: String): Int? = load().takeIf { it.current == id }?.parts

    internal suspend fun remember(id: String, parts: Int) = save(load().copy(current = id, parts = parts))

    suspend fun clear() = store.save("")

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
