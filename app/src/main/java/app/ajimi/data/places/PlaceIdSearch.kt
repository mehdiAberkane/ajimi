package app.ajimi.data.places

import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.RestaurantDao
import app.ajimi.domain.journal.EntityType
import app.ajimi.domain.restaurant.GooglePlace
import app.ajimi.domain.restaurant.PlaceLink
import app.ajimi.sync.firebase.TextStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

/** Où en est la recherche des Place ID. */
data class PlaceIdCounts(
    /** Fiches avec un lien Google, sans Place ID, pas encore refusées. */
    val remaining: Int = 0,
    /** Liens que Google n'a pas reconnus : ils ne sont plus redemandés. */
    val unresolved: Int = 0,
)

/** @param later liens que Google n'a pas pu traiter cette fois : ils restent dans la file, après les autres. */
data class PlaceIdBatch(val found: Int, val unresolved: Int, val later: Int)

/** Le lot en cours, ou le dernier fini. */
data class PlaceIdRun(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val last: PlaceIdBatch? = null,
    /** Pourquoi le dernier lot s'est arrêté avant la fin. Ce qui était trouvé avant reste enregistré. */
    val failure: IOException? = null,
)

/**
 * Retrouve le Place ID des fiches par lots de [BATCH] (AJI-105), [GooglePlaces.MAX_URLS] liens par appel.
 *
 * Chaque appel est enregistré dès sa réponse : arrêter un lot, ou le voir coupé, ne perd rien, et le suivant reprend
 * là où il s'est arrêté. Un lien refusé est noté sur ce téléphone ([memory]) pour ne pas être redemandé en boucle.
 */
class PlaceIdSearch(
    private val dao: RestaurantDao,
    private val session: NotebookSession,
    private val places: GooglePlaces,
    private val key: suspend () -> String?,
    private val memory: TextStore,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()
    private val refused = MutableStateFlow<Set<String>?>(null)
    private val run = MutableStateFlow(PlaceIdRun())
    private var job: Job? = null

    /** Remis à plus tard depuis l'ouverture de l'app : ils passent après les autres, sinon ils boucheraient la file. */
    private val postponed = mutableSetOf<String>()

    val state: StateFlow<PlaceIdRun> = run.asStateFlow()

    val counts: Flow<PlaceIdCounts> = combine(dao.observeWithoutPlace(), refused) { links, refused ->
        val known = refused ?: loadRefused()
        val google = links.filter { GooglePlace.canResolve(it.url) }
        val unresolved = google.count { it.memory in known }
        PlaceIdCounts(remaining = google.size - unresolved, unresolved = unresolved)
    }

    /** Lance un lot, sauf s'il y en a déjà un. */
    fun start() = start {}

    private fun start(before: suspend () -> Unit) {
        if (run.value.running) return
        run.value = PlaceIdRun(running = true)
        job = scope.launch {
            try {
                before()
                val batch = batch { done, total -> run.update { it.copy(done = done, total = total) } }
                run.update { it.copy(running = false, last = batch) }
            } catch (e: IOException) {
                run.update { it.copy(running = false, failure = e) }
            } catch (e: CancellationException) {
                run.update { it.copy(running = false) }
                throw e
            }
        }
    }

    /** Oublie les refus de Google, puis lance un lot : un lien refusé l'a peut-être été à tort (AJI-126). */
    fun retryUnresolved() {
        if (run.value.running) return
        start {
            mutex.withLock {
                memory.save("")
                refused.value = emptySet()
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    /** Un lot d'au plus [BATCH] fiches. Lève les refus de Google, après avoir gardé ce qui était trouvé. */
    internal suspend fun batch(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): PlaceIdBatch = mutex.withLock {
        val apiKey = key() ?: throw PlacesRefusedException(PlacesRefusal.INVALID_KEY, PlacesApi.MAPS_TOOLS)
        val links = dao.observeWithoutPlace().first().sortedBy { it.memory in postponed }
        val queue = GooglePlace.pending(links, loadRefused(), BATCH)
        var found = 0
        var unresolved = 0
        var later = 0
        onProgress(0, queue.size)
        queue.chunked(GooglePlaces.MAX_URLS).forEachIndexed { index, chunk ->
            val answers = places.resolve(apiKey, chunk.map { it.url })
            val newlyRefused = mutableListOf<String>()
            chunk.zip(answers).forEach { (link, answer) ->
                when (answer) {
                    is Resolution.Found -> if (save(link, answer.placeId)) found++
                    Resolution.Unknown -> {
                        newlyRefused += link.memory
                        unresolved++
                    }
                    Resolution.Later -> {
                        postponed += link.memory
                        later++
                    }
                }
            }
            if (newlyRefused.isNotEmpty()) remember(newlyRefused)
            onProgress(minOf((index + 1) * GooglePlaces.MAX_URLS, queue.size), queue.size)
        }
        PlaceIdBatch(found, unresolved, later)
    }

    /** N'écrit que si la fiche n'a toujours pas de Place ID et garde le même lien : jamais de remplacement. */
    private suspend fun save(link: PlaceLink, placeId: String): Boolean {
        val now = dao.get(link.restaurantId) ?: return false
        if (now.placeId.isNotEmpty() || now.sourceUrl != link.url) return false
        session.patch(EntityType.RESTAURANT, link.restaurantId, mapOf(FIELD to JsonPrimitive(placeId)))
        return true
    }

    private suspend fun loadRefused(): Set<String> = refused.value
        ?: memory.load().orEmpty().lineSequence().filter { it.isNotBlank() }.toSet().also { refused.value = it }

    private suspend fun remember(lines: List<String>) {
        val all = loadRefused() + lines
        memory.save(all.joinToString("\n"))
        refused.value = all
    }

    companion object {
        const val BATCH = 100
        const val FIELD = "placeId"
    }
}
